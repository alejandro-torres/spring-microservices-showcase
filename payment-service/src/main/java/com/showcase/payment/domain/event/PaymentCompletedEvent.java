package com.showcase.payment.domain.event;

import java.time.Instant;

/** The order has been charged: it can be confirmed. */
public record PaymentCompletedEvent(Long paymentId, Long orderId, Instant occurredAt) {
}
