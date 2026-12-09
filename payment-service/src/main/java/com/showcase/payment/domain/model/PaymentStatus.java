package com.showcase.payment.domain.model;

/**
 * Lifecycle of a payment, modelled on the statuses of a Stripe PaymentIntent.
 * <ul>
 *   <li>PENDING: stored, but the gateway does not know it yet (the intent is created right after the commit).</li>
 *   <li>REQUIRES_PAYMENT_METHOD: the gateway has the intent and waits for a card.</li>
 *   <li>REQUIRES_ACTION: the card asks the customer for an extra step (3-D Secure).</li>
 *   <li>PROCESSING: the gateway is charging it and will tell the result later.</li>
 *   <li>SUCCEEDED, FAILED, CANCELLED and REFUNDED: closed (a succeeded payment can still be refunded).</li>
 * </ul>
 * A declined card closes the payment as FAILED: the order is rejected and its stock released, instead of letting
 * the customer try another card while the stock stays blocked.
 */
public enum PaymentStatus {

    PENDING,
    REQUIRES_PAYMENT_METHOD,
    REQUIRES_ACTION,
    PROCESSING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
    REFUNDED;

    public boolean canTransitionTo(PaymentStatus target) {
        return switch (this) {
            case PENDING -> target == REQUIRES_PAYMENT_METHOD || target == FAILED || target == CANCELLED;
            case REQUIRES_PAYMENT_METHOD, REQUIRES_ACTION -> target == REQUIRES_ACTION || target == PROCESSING
                    || target == SUCCEEDED || target == FAILED || target == CANCELLED;
            case PROCESSING -> target == SUCCEEDED || target == FAILED;
            case SUCCEEDED -> target == REFUNDED;
            case FAILED, CANCELLED, REFUNDED -> false;
        };
    }
}
