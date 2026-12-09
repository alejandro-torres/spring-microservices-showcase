package com.showcase.payment.application.service;

import com.showcase.payment.application.client.GatewayPayment;
import com.showcase.payment.domain.model.Payment;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * The short transactions around the gateway calls. The services call the gateway without a transaction and use
 * this bean to save before and after; it is a separate bean so that {@code @Transactional} goes through the
 * Spring proxy (a call to a method of the same class would ignore it).
 */
public interface PaymentWriter {

    /** Registers the event and stores the order's payment, or returns the one that already exists. */
    Payment registerRequest(UUID eventId, Long orderId, Long customerId, BigDecimal amount, String currency);

    /** Stores the intent the gateway has just created. */
    Payment registerIntent(Long paymentId, String provider, GatewayPayment intent);

    /** Applies a status reported by the gateway and tells order-service when the result is final. */
    Payment applyResult(Long paymentId, GatewayPayment result);

    /** Registers the event and marks the order's payment as cancelled; the answer says what the gateway must do. */
    CancellationPlan registerOrderCancellation(UUID eventId, Long orderId);

    Payment markRefunded(Long paymentId);
}
