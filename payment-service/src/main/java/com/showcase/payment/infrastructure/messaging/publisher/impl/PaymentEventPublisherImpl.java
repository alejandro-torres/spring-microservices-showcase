package com.showcase.payment.infrastructure.messaging.publisher.impl;

import com.showcase.common.infrastructure.messaging.outbox.OutboxEventWriter;
import com.showcase.events.EventTypes;
import com.showcase.payment.domain.event.PaymentCompletedEvent;
import com.showcase.payment.domain.event.PaymentFailedEvent;
import com.showcase.payment.domain.messaging.PaymentEventPublisher;
import com.showcase.payment.infrastructure.messaging.mapper.PaymentMessageMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Sends nothing to RabbitMQ: it stores the message in the outbox within the current transaction
 * ({@code Propagation.MANDATORY}). The actual send is done by the {@code OutboxPublisher} once the transaction
 * has committed.
 */
@Component
@RequiredArgsConstructor
public class PaymentEventPublisherImpl implements PaymentEventPublisher {

    static final String AGGREGATE_TYPE = "Payment";

    private final OutboxEventWriter outbox;
    private final PaymentMessageMapper mapper;

    @Override
    public void publish(PaymentCompletedEvent event) {
        outbox.append(AGGREGATE_TYPE, event.paymentId(), EventTypes.PAYMENT_COMPLETED, mapper.toMessage(event),
                event.occurredAt());
    }

    @Override
    public void publish(PaymentFailedEvent event) {
        outbox.append(AGGREGATE_TYPE, event.paymentId(), EventTypes.PAYMENT_FAILED, mapper.toMessage(event),
                event.occurredAt());
    }
}
