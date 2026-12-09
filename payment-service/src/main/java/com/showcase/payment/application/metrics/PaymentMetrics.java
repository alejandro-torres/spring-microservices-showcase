package com.showcase.payment.application.metrics;

/**
 * Business metrics of payments (outbound port). The {@code *ServiceImpl} classes only know this interface; the
 * Micrometer implementation is in the infrastructure and only counts what actually commits.
 */
public interface PaymentMetrics {

    void paymentRequested();

    void paymentSucceeded();

    /** @param detail the gateway's failure code (card_declined...), or null */
    void paymentFailed(String detail);

    void paymentCancelled();

    void paymentRefunded();
}
