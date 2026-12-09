package com.showcase.order.infrastructure.messaging.listener;

import com.showcase.common.infrastructure.messaging.error.LoggingRabbitListenerErrorHandler;
import com.showcase.events.EventEnvelopeDTO;
import com.showcase.events.payment.PaymentCompletedMessageDTO;
import com.showcase.events.payment.PaymentFailedMessageDTO;
import com.showcase.order.application.service.OrderSagaService;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Inbound adapter for payment-service's answers in the saga. Like a controller: it converts the message and
 * calls the service interface, with no business logic or transaction of its own.
 */
@Component
@RequiredArgsConstructor
public class PaymentEventsListener {

    private final OrderSagaService sagaService;

    @RabbitListener(queues = "${showcase.messaging.consumers.payment-completed.queue}",
            errorHandler = LoggingRabbitListenerErrorHandler.BEAN_NAME)
    public void onPaymentCompleted(EventEnvelopeDTO<PaymentCompletedMessageDTO> envelope) {
        sagaService.paymentCompleted(envelope.eventId(), envelope.payload().orderId());
    }

    @RabbitListener(queues = "${showcase.messaging.consumers.payment-failed.queue}",
            errorHandler = LoggingRabbitListenerErrorHandler.BEAN_NAME)
    public void onPaymentFailed(EventEnvelopeDTO<PaymentFailedMessageDTO> envelope) {
        PaymentFailedMessageDTO payload = envelope.payload();
        sagaService.paymentFailed(envelope.eventId(), payload.orderId(), payload.reason());
    }
}
