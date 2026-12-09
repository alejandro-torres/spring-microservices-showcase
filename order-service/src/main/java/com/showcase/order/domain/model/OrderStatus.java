package com.showcase.order.domain.model;

/**
 * Lifecycle of an order. PENDING awaits the stock reservation (saga with product-service): with stock it moves to
 * AWAITING_PAYMENT, without it to REJECTED. AWAITING_PAYMENT awaits the charge (saga with payment-service), which
 * moves it to CONFIRMED or, if the payment fails, to REJECTED (its stock is then released).
 * <p>
 * An order is cancelled while AWAITING_PAYMENT or CONFIRMED: its stock is reserved and the cancellation returns it
 * (and cancels or refunds the payment). While it is PENDING the stock reservation is still running.
 */
public enum OrderStatus {

    PENDING,
    AWAITING_PAYMENT,
    CONFIRMED,
    REJECTED,
    CANCELLED;

    public boolean canTransitionTo(OrderStatus target) {
        return switch (this) {
            case PENDING -> target == AWAITING_PAYMENT || target == REJECTED;
            case AWAITING_PAYMENT -> target == CONFIRMED || target == REJECTED || target == CANCELLED;
            case CONFIRMED -> target == CANCELLED;
            case REJECTED, CANCELLED -> false;
        };
    }

    /** Final statuses: the order no longer changes and can be deleted. */
    public boolean isFinal() {
        return this == REJECTED || this == CANCELLED;
    }
}
