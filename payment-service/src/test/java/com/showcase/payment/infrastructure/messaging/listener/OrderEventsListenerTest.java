package com.showcase.payment.infrastructure.messaging.listener;

import static org.mockito.Mockito.verify;

import com.showcase.events.EventEnvelopeDTO;
import com.showcase.events.order.OrderCancelledMessageDTO;
import com.showcase.events.order.OrderLineMessageDTO;
import com.showcase.events.order.OrderPaymentRequestedMessageDTO;
import com.showcase.payment.application.service.PaymentSagaService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrderEventsListenerTest {

    private static final UUID EVENT_ID = UUID.randomUUID();

    @Mock
    private PaymentSagaService sagaService;

    @InjectMocks
    private OrderEventsListener listener;

    @Nested
    @DisplayName("order-service messages")
    class Messages {

        @Test
        @DisplayName("order.payment-requested requests the payment with the envelope's eventId")
        void onPaymentRequested_shouldRequestPayment() {
            // when
            listener.onPaymentRequested(envelope("order.payment-requested",
                    new OrderPaymentRequestedMessageDTO(7L, 3L, new BigDecimal("30.00"), "EUR")));

            // then
            verify(sagaService).requestPayment(EVENT_ID, 7L, 3L, new BigDecimal("30.00"), "EUR");
        }

        @Test
        @DisplayName("order.cancelled cancels or refunds the order's payment")
        void onOrderCancelled_shouldCancelPayment() {
            // when
            listener.onOrderCancelled(envelope("order.cancelled",
                    new OrderCancelledMessageDTO(7L, List.of(new OrderLineMessageDTO(10L, 2)))));

            // then
            verify(sagaService).cancelForOrder(EVENT_ID, 7L);
        }
    }

    private static <T> EventEnvelopeDTO<T> envelope(String type, T payload) {
        return new EventEnvelopeDTO<>(EVENT_ID, type, 1, Instant.now(), "order-service", payload);
    }
}
