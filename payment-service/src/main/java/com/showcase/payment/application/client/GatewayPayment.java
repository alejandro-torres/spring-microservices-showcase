package com.showcase.payment.application.client;

import com.showcase.payment.domain.model.PaymentStatus;

/**
 * State of an intent at the gateway.
 *
 * @param id          the gateway's reference (e.g. {@code pi_...} in Stripe)
 * @param status      its status translated to the domain's
 * @param failureCode the gateway's code when it failed (e.g. {@code card_declined}), or null
 */
public record GatewayPayment(String id, PaymentStatus status, String failureCode) {
}
