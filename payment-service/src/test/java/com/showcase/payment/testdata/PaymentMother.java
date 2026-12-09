package com.showcase.payment.testdata;

import com.showcase.payment.domain.model.Payment;
import com.showcase.payment.domain.model.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;

/** Payments in each status, as they would come from the database. */
public final class PaymentMother {

    public static final Long PAYMENT_ID = 1L;
    public static final Long ORDER_ID = 7L;
    public static final Long CUSTOMER_ID = 3L;
    public static final BigDecimal AMOUNT = new BigDecimal("30.00");
    public static final String CURRENCY = "EUR";
    public static final String INTENT_ID = "pi_test_1";
    public static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");

    private PaymentMother() {
    }

    /** Stored, without an intent at the gateway yet. */
    public static Payment pending() {
        return payment(PaymentStatus.PENDING, null, false);
    }

    public static Payment awaitingPaymentMethod() {
        return payment(PaymentStatus.REQUIRES_PAYMENT_METHOD, INTENT_ID, false);
    }

    public static Payment payment(PaymentStatus status) {
        return payment(status, status == PaymentStatus.PENDING ? null : INTENT_ID, false);
    }

    public static Payment payment(PaymentStatus status, String intentId, boolean orderCancelled) {
        return new Payment(PAYMENT_ID, ORDER_ID, CUSTOMER_ID, AMOUNT, CURRENCY, status,
                intentId == null ? null : "fake", intentId, status == PaymentStatus.FAILED ? "card_declined" : null,
                orderCancelled, true, 0L, NOW, NOW);
    }
}
