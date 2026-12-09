package com.showcase.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.showcase.events.EventEnvelopeDTO;
import com.showcase.events.order.OrderCancelledMessageDTO;
import com.showcase.events.order.OrderLineMessageDTO;
import com.showcase.events.order.OrderPaymentRequestedMessageDTO;
import com.showcase.payment.application.service.PaymentService;
import com.showcase.payment.domain.model.Payment;
import com.showcase.payment.domain.model.PaymentStatus;
import com.showcase.payment.domain.repository.CancelledOrderRepository;
import com.showcase.payment.domain.repository.PaymentRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The payment saga through real RabbitMQ and PostgreSQL with the fake gateway: this test plays order-service,
 * sending its events to the {@code order.events} exchange and reading what payment-service publishes.
 */
@SpringBootTest(properties = {
        "showcase.messaging.outbox.initial-delay=0s",
        "showcase.messaging.outbox.fixed-delay=200ms"})
@Import(TestcontainersConfiguration.class)
class PaymentSagaIT {

    /** Test queue that receives everything payment-service publishes. */
    private static final String PAYMENT_EVENTS_PROBE = "it.payment-events";
    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    private static final AtomicLong ORDER_IDS = new AtomicLong(1_000);

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private CancelledOrderRepository cancelledOrders;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private AmqpAdmin amqpAdmin;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private JsonMapper jsonMapper;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @BeforeEach
    void setUp() {
        amqpAdmin.declareQueue(new Queue(PAYMENT_EVENTS_PROBE, false));
        amqpAdmin.declareBinding(new Binding(PAYMENT_EVENTS_PROBE, Binding.DestinationType.QUEUE, "payment.events",
                "payment.*", null));
        amqpAdmin.purgeQueue(PAYMENT_EVENTS_PROBE, false);
    }

    @Nested
    @DisplayName("payment request")
    class Request {

        @Test
        @DisplayName("order.payment-requested creates the payment and its intent at the gateway")
        void paymentRequested_shouldCreateIntent() {
            // given
            long orderId = ORDER_IDS.incrementAndGet();

            // when
            requestPayment(orderId);

            // then
            Payment payment = awaitStatus(orderId, PaymentStatus.REQUIRES_PAYMENT_METHOD);
            assertThat(payment.getAmount()).isEqualByComparingTo("30.00");
            assertThat(payment.getCurrency()).isEqualTo("EUR");
            assertThat(payment.getProvider()).isEqualTo("fake");
            assertThat(payment.getProviderPaymentId()).startsWith("pi_fake_");
        }

        @Test
        @DisplayName("a duplicate request creates a single payment")
        void duplicateRequest_shouldCreateOnePayment() {
            // given
            long orderId = ORDER_IDS.incrementAndGet();
            UUID eventId = UUID.randomUUID();
            send("order.payment-requested", eventId,
                    new OrderPaymentRequestedMessageDTO(orderId, 3L, new BigDecimal("30.00"), "EUR"));
            awaitStatus(orderId, PaymentStatus.REQUIRES_PAYMENT_METHOD);

            // when
            send("order.payment-requested", eventId,
                    new OrderPaymentRequestedMessageDTO(orderId, 3L, new BigDecimal("30.00"), "EUR"));

            // then
            await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                    assertThat(jdbcClient.sql("SELECT count(*) FROM payments WHERE order_id = :id")
                            .param("id", orderId).query(Long.class).single()).isEqualTo(1));
        }
    }

    @Nested
    @DisplayName("confirmation")
    class Confirmation {

        @Test
        @DisplayName("a valid card charges the payment and publishes payment.completed")
        void confirmWithVisa_shouldPublishCompleted() {
            // given
            long orderId = ORDER_IDS.incrementAndGet();
            requestPayment(orderId);
            awaitStatus(orderId, PaymentStatus.REQUIRES_PAYMENT_METHOD);

            // when
            Payment payment = paymentService.confirm(orderId, "pm_card_visa");

            // then
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
            JsonNode completed = nextPaymentEvent("payment.completed", orderId);
            assertThat(completed.at("/payload/paymentId").asLong()).isEqualTo(payment.getId());
            assertThat(completed.get("source").asString()).isEqualTo("payment-service");
        }

        @Test
        @DisplayName("a declined card fails the payment and publishes payment.failed with the gateway's code")
        void confirmDeclined_shouldPublishFailed() {
            // given
            long orderId = ORDER_IDS.incrementAndGet();
            requestPayment(orderId);
            awaitStatus(orderId, PaymentStatus.REQUIRES_PAYMENT_METHOD);

            // when
            Payment payment = paymentService.confirm(orderId, "pm_card_chargeDeclined");

            // then
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
            JsonNode failed = nextPaymentEvent("payment.failed", orderId);
            assertThat(failed.at("/payload/reason").asString()).isEqualTo("PAYMENT_FAILED");
            assertThat(failed.at("/payload/detail").asString()).isEqualTo("card_declined");
        }
    }

    @Nested
    @DisplayName("order cancellation")
    class Cancellation {

        @Test
        @DisplayName("cancelling a paid order refunds its payment")
        void cancelPaidOrder_shouldRefund() {
            // given
            long orderId = ORDER_IDS.incrementAndGet();
            requestPayment(orderId);
            awaitStatus(orderId, PaymentStatus.REQUIRES_PAYMENT_METHOD);
            paymentService.confirm(orderId, "pm_card_visa");

            // when
            cancelOrder(orderId);

            // then
            Payment payment = awaitStatus(orderId, PaymentStatus.REFUNDED);
            assertThat(payment.isOrderCancelled()).isTrue();
        }

        @Test
        @DisplayName("cancelling an unpaid order cancels its intent without telling order-service")
        void cancelUnpaidOrder_shouldCancel() {
            // given
            long orderId = ORDER_IDS.incrementAndGet();
            requestPayment(orderId);
            awaitStatus(orderId, PaymentStatus.REQUIRES_PAYMENT_METHOD);

            // when
            cancelOrder(orderId);

            // then
            awaitStatus(orderId, PaymentStatus.CANCELLED);
            assertNoPaymentEvent(orderId);
        }

        @Test
        @DisplayName("a cancellation arriving before the payment request is recorded and the payment is created "
                + "cancelled, with no intent and no event")
        void cancellationBeforeRequest_shouldCreateCancelledPayment() {
            // given: the cancellation is processed first and recorded
            long orderId = ORDER_IDS.incrementAndGet();
            cancelOrder(orderId);
            await().atMost(TIMEOUT).until(() -> cancelledOrders.isCancelled(orderId));

            // when
            requestPayment(orderId);

            // then
            awaitStatus(orderId, PaymentStatus.CANCELLED);
            assertThat(paymentService.findByOrderId(orderId).getProviderPaymentId()).isNull();
            assertNoPaymentEvent(orderId);
        }
    }

    private void requestPayment(long orderId) {
        send("order.payment-requested", UUID.randomUUID(),
                new OrderPaymentRequestedMessageDTO(orderId, 3L, new BigDecimal("30.00"), "EUR"));
    }

    private void cancelOrder(long orderId) {
        send("order.cancelled", UUID.randomUUID(),
                new OrderCancelledMessageDTO(orderId, List.of(new OrderLineMessageDTO(10L, 2))));
    }

    private void send(String routingKey, UUID eventId, Object payload) {
        var envelope = new EventEnvelopeDTO<>(eventId, routingKey, 1, Instant.now(), "order-service", payload);
        Message message = MessageBuilder.withBody(jsonMapper.writeValueAsBytes(envelope))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setMessageId(eventId.toString())
                .setType(routingKey)
                .build();
        rabbitTemplate.send("order.events", routingKey, message);
    }

    /** Next event of the given type that payment-service publishes for that order (discards the others). */
    /** No event about that order for 2 s (those of other tests are discarded). */
    private void assertNoPaymentEvent(long orderId) {
        long deadline = System.currentTimeMillis() + 2_000;
        while (System.currentTimeMillis() < deadline) {
            Message message = rabbitTemplate.receive(PAYMENT_EVENTS_PROBE, 500);
            if (message != null) {
                assertThat(jsonMapper.readTree(message.getBody()).at("/payload/orderId").asLong())
                        .as("event %s about order %d", message.getMessageProperties().getType(), orderId)
                        .isNotEqualTo(orderId);
            }
        }
    }

    private JsonNode nextPaymentEvent(String eventType, long orderId) {
        long deadline = System.currentTimeMillis() + TIMEOUT.toMillis();
        while (System.currentTimeMillis() < deadline) {
            Message message = rabbitTemplate.receive(PAYMENT_EVENTS_PROBE, 1_000);
            if (message != null && eventType.equals(message.getMessageProperties().getType())) {
                JsonNode event = jsonMapper.readTree(message.getBody());
                if (event.at("/payload/orderId").asLong() == orderId) {
                    return event;
                }
            }
        }
        throw new AssertionError("No event was published: " + eventType);
    }

    private Payment awaitStatus(long orderId, PaymentStatus expected) {
        return await().atMost(TIMEOUT).until(() -> paymentRepository.findByOrderId(orderId),
                payment -> payment.map(found -> found.getStatus() == expected).orElse(false))
                .orElseThrow();
    }
}
