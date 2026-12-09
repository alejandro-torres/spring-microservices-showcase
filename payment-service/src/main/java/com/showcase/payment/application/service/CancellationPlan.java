package com.showcase.payment.application.service;

import com.showcase.payment.domain.model.CancellationAction;
import com.showcase.payment.domain.model.Payment;
import java.util.Optional;

/**
 * What is left to do at the gateway for a cancelled order. {@code payment} is empty when the order was cancelled
 * before its payment existed: there is nothing to cancel yet.
 */
public record CancellationPlan(Long orderId, Optional<Payment> payment, CancellationAction action) {

    public static CancellationPlan of(Payment payment, CancellationAction action) {
        return new CancellationPlan(payment.getOrderId(), Optional.of(payment), action);
    }

    public static CancellationPlan noPayment(Long orderId) {
        return new CancellationPlan(orderId, Optional.empty(), CancellationAction.NONE);
    }
}
