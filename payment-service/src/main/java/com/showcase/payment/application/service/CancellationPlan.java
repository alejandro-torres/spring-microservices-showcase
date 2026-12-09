package com.showcase.payment.application.service;

import com.showcase.payment.domain.model.CancellationAction;
import com.showcase.payment.domain.model.Payment;

/** A payment whose order was cancelled and what is left to do at the gateway. */
public record CancellationPlan(Payment payment, CancellationAction action) {
}
