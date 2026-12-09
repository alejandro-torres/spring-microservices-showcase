package com.showcase.payment.application.client;

import java.math.BigDecimal;

/**
 * Data to create an intent. {@code idempotencyKey} is derived from the order: if the creation is repeated after
 * a failure, the gateway returns the same intent instead of creating a second one.
 */
public record PaymentIntentCommand(Long orderId, BigDecimal amount, String currency, String idempotencyKey) {

    public static PaymentIntentCommand forOrder(Long orderId, BigDecimal amount, String currency) {
        return new PaymentIntentCommand(orderId, amount, currency, "intent-" + orderId);
    }
}
