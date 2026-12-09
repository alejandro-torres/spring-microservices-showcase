package com.showcase.payment.infrastructure.messaging.mapper;

import com.showcase.events.payment.PaymentCompletedMessageDTO;
import com.showcase.events.payment.PaymentFailedMessageDTO;
import com.showcase.payment.domain.event.PaymentCompletedEvent;
import com.showcase.payment.domain.event.PaymentFailedEvent;
import org.mapstruct.Mapper;

/**
 * Domain events (internal) → MessageDTO (public contract in events-contract). Separating them allows changing
 * the domain without breaking consumers, and vice versa.
 */
@Mapper(componentModel = "spring")
public interface PaymentMessageMapper {

    PaymentCompletedMessageDTO toMessage(PaymentCompletedEvent event);

    PaymentFailedMessageDTO toMessage(PaymentFailedEvent event);
}
