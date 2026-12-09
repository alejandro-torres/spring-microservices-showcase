package com.showcase.payment.domain.messaging;

import com.showcase.payment.domain.event.PaymentCompletedEvent;
import com.showcase.payment.domain.event.PaymentFailedEvent;

/**
 * Publishing of payment events (outbound port). It is called within the transaction of the business change:
 * the event is stored with it and sent later.
 */
public interface PaymentEventPublisher {

    void publish(PaymentCompletedEvent event);

    void publish(PaymentFailedEvent event);
}
