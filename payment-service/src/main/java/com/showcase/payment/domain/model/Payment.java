package com.showcase.payment.domain.model;

import com.showcase.common.domain.exception.BusinessRuleException;
import com.showcase.common.domain.exception.InvalidRequestException;
import com.showcase.common.domain.model.AuditedModel;
import com.showcase.payment.domain.exception.PaymentErrorCode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The charge of one order. The gateway (Stripe or the fake one) is the source of truth of the money; this model
 * keeps its last known status and decides what is allowed, so a late or repeated gateway answer never breaks the
 * saga: moving to the status the payment already has does nothing.
 * <p>
 * {@code orderCancelled} remembers that the order was cancelled while the payment was still alive. With it, a
 * charge that succeeds after the cancellation (the customer confirmed while the order was being cancelled) is
 * refunded instead of confirming an order that no longer exists.
 */
public class Payment extends AuditedModel {

    public static final String REASON_FAILED = "PAYMENT_FAILED";
    public static final String REASON_EXPIRED = "PAYMENT_EXPIRED";
    static final int MAX_FAILURE_CODE = 100;
    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");

    private final Long orderId;
    private final Long customerId;
    private final BigDecimal amount;
    private final String currency;
    private PaymentStatus status;
    private String provider;
    private String providerPaymentId;
    private String failureCode;
    private boolean orderCancelled;

    public Payment(Long id, Long orderId, Long customerId, BigDecimal amount, String currency, PaymentStatus status,
                   String provider, String providerPaymentId, String failureCode, boolean orderCancelled,
                   boolean active, Long version, Instant createdAt, Instant updatedAt) {
        super(id, active, version, createdAt, updatedAt);
        this.orderId = orderId;
        this.customerId = customerId;
        this.amount = amount;
        this.currency = currency;
        this.status = status;
        this.provider = provider;
        this.providerPaymentId = providerPaymentId;
        this.failureCode = failureCode;
        this.orderCancelled = orderCancelled;
    }

    public static Payment create(Long orderId, Long customerId, BigDecimal amount, String currency) {
        requireValid(orderId != null && orderId > 0, "orderId");
        requireValid(customerId != null && customerId > 0, "customerId");
        requireValid(amount != null && amount.signum() > 0 && amount.scale() <= 2, "amount");
        requireValid(currency != null && CURRENCY.matcher(currency).matches(), "currency");
        return new Payment(null, orderId, customerId, amount, currency, PaymentStatus.PENDING, null, null, null,
                false, true, null, null, null);
    }

    /**
     * The gateway has created the intent. If the order was cancelled in the meantime the payment is already
     * CANCELLED: the reference is kept so the service can cancel that intent at the gateway too.
     */
    public void registerIntent(String provider, String providerPaymentId) {
        this.provider = Objects.requireNonNull(provider, "provider");
        this.providerPaymentId = Objects.requireNonNull(providerPaymentId, "providerPaymentId");
        if (status == PaymentStatus.PENDING) {
            transitionTo(PaymentStatus.REQUIRES_PAYMENT_METHOD);
        }
    }

    /** Only a payment waiting for a card, whose order is still alive, can be confirmed. */
    public void checkConfirmable() {
        if (status != PaymentStatus.REQUIRES_PAYMENT_METHOD || orderCancelled) {
            throw new BusinessRuleException(PaymentErrorCode.PAYMENT_NOT_CONFIRMABLE, getId(),
                    orderCancelled ? PaymentStatus.CANCELLED : status);
        }
    }

    /**
     * Applies a status reported by the gateway.
     *
     * @param failureCode the gateway's code when it fails (e.g. {@code card_declined}); ignored otherwise
     * @return whether the status changed (false if the payment already had it: a repeated answer)
     */
    public boolean moveTo(PaymentStatus target, String failureCode) {
        if (status == target) {
            return false;
        }
        transitionTo(target);
        if (target == PaymentStatus.FAILED) {
            this.failureCode = failureCode == null || failureCode.length() <= MAX_FAILURE_CODE ? failureCode
                    : failureCode.substring(0, MAX_FAILURE_CODE);
        }
        return true;
    }

    /**
     * The order has been cancelled. A payment the gateway does not know yet is cancelled here and now; for the
     * others the answer says what to ask the gateway. A payment being processed is left alone: when the result
     * arrives, a success is refunded ({@link #needsRefund()}).
     */
    public CancellationAction cancelForOrder() {
        orderCancelled = true;
        return switch (status) {
            case PENDING -> {
                transitionTo(PaymentStatus.CANCELLED);
                yield CancellationAction.NONE;
            }
            case REQUIRES_PAYMENT_METHOD, REQUIRES_ACTION -> CancellationAction.CANCEL;
            case SUCCEEDED -> CancellationAction.REFUND;
            case PROCESSING, FAILED, CANCELLED, REFUNDED -> CancellationAction.NONE;
        };
    }

    /** Charged for an order that has been cancelled: the money must go back. */
    public boolean needsRefund() {
        return orderCancelled && status == PaymentStatus.SUCCEEDED;
    }

    /** order-service only hears about the result while the order is waiting for it. */
    public boolean shouldNotifyOrder() {
        return !orderCancelled;
    }

    private void transitionTo(PaymentStatus target) {
        if (!status.canTransitionTo(target)) {
            throw new BusinessRuleException(PaymentErrorCode.INVALID_STATUS_TRANSITION, status, target);
        }
        this.status = target;
    }

    private static void requireValid(boolean valid, String field) {
        if (!valid) {
            throw new InvalidRequestException(PaymentErrorCode.INVALID_PAYMENT_DATA, field);
        }
    }

    public Long getOrderId() {
        return orderId;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public String getProvider() {
        return provider;
    }

    public String getProviderPaymentId() {
        return providerPaymentId;
    }

    public String getFailureCode() {
        return failureCode;
    }

    public boolean isOrderCancelled() {
        return orderCancelled;
    }
}
