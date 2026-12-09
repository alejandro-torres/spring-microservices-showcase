package com.showcase.payment.domain.repository;

import java.time.Instant;

/**
 * Orders cancelled before their payment existed. Without this record the cancellation would have nowhere to be
 * stored, and the payment created later would stay open for an order that no longer exists.
 */
public interface CancelledOrderRepository {

    /** Remembers that the order was cancelled; registering it again has no effect. */
    void register(Long orderId, Instant cancelledAt);

    boolean isCancelled(Long orderId);
}
