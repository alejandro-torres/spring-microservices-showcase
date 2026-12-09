package com.showcase.order.infrastructure.messaging.listener;

import static org.mockito.Mockito.verify;

import com.showcase.events.EventEnvelopeDTO;
import com.showcase.events.payment.PaymentCompletedMessageDTO;
import com.showcase.events.payment.PaymentFailedMessageDTO;
import com.showcase.order.application.service.OrderSagaService;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentEventsListenerTest {

    private static final UUID EVENT_ID = UUID.randomUUID();

    @Mock
    private OrderSagaService sagaService;

    @InjectMocks
    private PaymentEventsListener listener;

    @Nested
    @DisplayName("payment-service messages")
    class Messages {

        @Test
        @DisplayName("payment.completed confirms the order with the envelope's eventId")
        void onPaymentCompleted_shouldConfirm() {
            // when
            listener.onPaymentCompleted(envelope("payment.completed", new PaymentCompletedMessageDTO(7L, 1L)));

            // then
            verify(sagaService).paymentCompleted(EVENT_ID, 7L);
        }

        @Test
        @DisplayName("payment.failed rejects the order with the reason")
        void onPaymentFailed_shouldReject() {
            // when
            listener.onPaymentFailed(envelope("payment.failed",
                    new PaymentFailedMessageDTO(7L, 1L, "PAYMENT_FAILED", "card_declined")));

            // then
            verify(sagaService).paymentFailed(EVENT_ID, 7L, "PAYMENT_FAILED");
        }
    }

    private static <T> EventEnvelopeDTO<T> envelope(String type, T payload) {
        return new EventEnvelopeDTO<>(EVENT_ID, type, 1, Instant.now(), "payment-service", payload);
    }
}
