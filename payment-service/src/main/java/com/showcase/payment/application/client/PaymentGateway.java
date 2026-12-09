package com.showcase.payment.application.client;

/**
 * Payment gateway (outbound port): Stripe in test mode or a fake gateway, chosen with
 * {@code showcase.payment.provider}. Every call can be repeated safely: the creation and the refund carry an
 * idempotency key, and cancelling or confirming twice gives back the intent's current status.
 * <p>
 * A technical failure (timeout, gateway down) is an {@code ExternalServiceException} with
 * {@code PAYMENT_GATEWAY_UNAVAILABLE}: the REST call answers 503 and a message is retried. Never call it inside
 * a transaction.
 */
public interface PaymentGateway {

    /** Name stored with each payment ({@code fake}, {@code stripe}). */
    String provider();

    /** Creates the intent of charging the order, waiting for a payment method. */
    GatewayPayment createIntent(PaymentIntentCommand command);

    /**
     * Confirms the intent with a payment method, as Stripe.js would do from a browser. A declined card is not an
     * exception but a FAILED result with the gateway's code.
     */
    GatewayPayment confirm(String providerPaymentId, String paymentMethodId);

    /** Cancels an intent that has not been charged. If it was charged meanwhile, the answer says SUCCEEDED. */
    GatewayPayment cancel(String providerPaymentId);

    /** Returns all the money of a charged intent. */
    void refund(String providerPaymentId, String idempotencyKey);
}
