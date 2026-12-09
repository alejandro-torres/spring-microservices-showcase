package com.showcase.order.infrastructure.messaging.publisher.impl;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import com.showcase.common.infrastructure.messaging.outbox.OutboxEventWriter;
import com.showcase.events.order.OrderCancelledMessageDTO;
import com.showcase.events.order.OrderCreatedMessageDTO;
import com.showcase.events.order.OrderLineMessageDTO;
import com.showcase.events.order.OrderPaymentRequestedMessageDTO;
import com.showcase.events.order.OrderRejectedMessageDTO;
import com.showcase.order.domain.event.OrderCancelledEvent;
import com.showcase.order.domain.event.OrderCreatedEvent;
import com.showcase.order.domain.event.OrderEventLine;
import com.showcase.order.domain.event.OrderPaymentRequestedEvent;
import com.showcase.order.domain.event.OrderRejectedEvent;
import com.showcase.order.infrastructure.messaging.mapper.OrderMessageMapperImpl;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrderEventPublisherImplTest {

    private static final Instant NOW = Instant.parse("2026-10-14T10:00:00Z");
    private static final List<OrderEventLine> LINES = List.of(new OrderEventLine(10L, 2));

    @Mock
    private OutboxEventWriter outbox;

    private OrderEventPublisherImpl publisher;

    @BeforeEach
    void setUp() {
        publisher = new OrderEventPublisherImpl(outbox, new OrderMessageMapperImpl());
    }

    @Nested
    @DisplayName("publish")
    class Publish {

        @Test
        @DisplayName("saves order.created in the outbox with the message's public contract")
        void publish_orderCreated_shouldAppendToOutbox() {
            // when
            publisher.publish(new OrderCreatedEvent(7L, 3L, LINES, NOW));

            // then
            verify(outbox).append(eq("Order"), eq(7L), eq("order.created"),
                    eq(new OrderCreatedMessageDTO(7L, 3L, List.of(new OrderLineMessageDTO(10L, 2)))), eq(NOW));
        }

        @Test
        @DisplayName("saves order.cancelled in the outbox with the lines to return")
        void publish_orderCancelled_shouldAppendToOutbox() {
            // when
            publisher.publish(new OrderCancelledEvent(7L, LINES, NOW));

            // then
            verify(outbox).append(eq("Order"), eq(7L), eq("order.cancelled"),
                    eq(new OrderCancelledMessageDTO(7L, List.of(new OrderLineMessageDTO(10L, 2)))), eq(NOW));
        }

        @Test
        @DisplayName("saves order.payment-requested in the outbox with the amount and currency")
        void publish_paymentRequested_shouldAppendToOutbox() {
            // when
            publisher.publish(new OrderPaymentRequestedEvent(7L, 3L, new BigDecimal("30.00"), "EUR", NOW));

            // then
            verify(outbox).append(eq("Order"), eq(7L), eq("order.payment-requested"),
                    eq(new OrderPaymentRequestedMessageDTO(7L, 3L, new BigDecimal("30.00"), "EUR")), eq(NOW));
        }

        @Test
        @DisplayName("saves order.rejected in the outbox with the reason and the lines to return")
        void publish_orderRejected_shouldAppendToOutbox() {
            // when
            publisher.publish(new OrderRejectedEvent(7L, "PAYMENT_FAILED", LINES, NOW));

            // then
            verify(outbox).append(eq("Order"), eq(7L), eq("order.rejected"), eq(new OrderRejectedMessageDTO(7L,
                    "PAYMENT_FAILED", List.of(new OrderLineMessageDTO(10L, 2)))), eq(NOW));
        }
    }
}
