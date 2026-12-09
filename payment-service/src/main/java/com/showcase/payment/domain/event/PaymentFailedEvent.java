package com.showcase.payment.domain.event;

import java.time.Instant;

/**
 * The order could not be charged: it must be rejected and its stock released.
 *
 * @param reason stable code ({@code PAYMENT_FAILED}, {@code PAYMENT_EXPIRED})
 * @param detail the gateway's code, if any (e.g. {@code card_declined})
 */
public record PaymentFailedEvent(Long paymentId, Long orderId, String reason, String detail, Instant occurredAt) {
}
