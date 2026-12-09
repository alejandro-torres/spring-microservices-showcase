package com.showcase.payment.infrastructure.messaging.listener;

import com.showcase.common.infrastructure.messaging.error.LoggingRabbitListenerErrorHandler;
import com.showcase.events.EventEnvelopeDTO;
import com.showcase.events.order.OrderCancelledMessageDTO;
import com.showcase.events.order.OrderPaymentRequestedMessageDTO;
import com.showcase.payment.application.service.PaymentSagaService;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Inbound adapter for order-service's events: it converts the message and calls the service interface, with no
 * business logic. If the service throws an exception, Spring AMQP retries or sends the message to the DLQ; the
 * ACK only happens if everything went well.
 */
@Component
@RequiredArgsConstructor
public class OrderEventsListener {

    private final PaymentSagaService sagaService;

    @RabbitListener(queues = "${showcase.messaging.consumers.order-payment-requested.queue}",
            errorHandler = LoggingRabbitListenerErrorHandler.BEAN_NAME)
    public void onPaymentRequested(EventEnvelopeDTO<OrderPaymentRequestedMessageDTO> envelope) {
        OrderPaymentRequestedMessageDTO payload = envelope.payload();
        sagaService.requestPayment(envelope.eventId(), payload.orderId(), payload.customerId(), payload.amount(),
                payload.currency());
    }

    @RabbitListener(queues = "${showcase.messaging.consumers.order-cancelled.queue}",
            errorHandler = LoggingRabbitListenerErrorHandler.BEAN_NAME)
    public void onOrderCancelled(EventEnvelopeDTO<OrderCancelledMessageDTO> envelope) {
        sagaService.cancelForOrder(envelope.eventId(), envelope.payload().orderId());
    }
}
