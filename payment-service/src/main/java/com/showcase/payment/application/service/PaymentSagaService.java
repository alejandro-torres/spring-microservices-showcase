package com.showcase.payment.application.service;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * order-service's events in the payment saga (inbound port of the listeners). Each operation can be repeated:
 * {@code eventId} is registered, and the payment's status decides what is still left to do, so a message
 * retried after a gateway failure finishes the job instead of being ignored as a duplicate.
 */
public interface PaymentSagaService {

    /** The order's stock is reserved: stores the payment and creates its intent at the gateway. */
    void requestPayment(UUID eventId, Long orderId, Long customerId, BigDecimal amount, String currency);

    /** The order has been cancelled: cancels the payment at the gateway or refunds it. */
    void cancelForOrder(UUID eventId, Long orderId);
}
