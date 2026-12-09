package com.showcase.order.application.service;

import java.util.UUID;

/**
 * The answers of product-service (stock) and payment-service (payment) in the order saga (inbound port of the
 * listeners). {@code eventId} makes each operation idempotent: a repeated message has no effect.
 */
public interface OrderSagaService {

    /** The stock is reserved: the order waits for its payment, which is requested from payment-service. */
    void stockReserved(UUID eventId, Long orderId);

    /** There is no stock: the order is rejected with the reason. */
    void stockReservationFailed(UUID eventId, Long orderId, String reason);

    /** The order has been charged: it is confirmed. */
    void paymentCompleted(UUID eventId, Long orderId);

    /** The order could not be charged: it is rejected and its stock released. */
    void paymentFailed(UUID eventId, Long orderId, String reason);
}
