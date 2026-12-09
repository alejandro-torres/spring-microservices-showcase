package com.showcase.order.domain.event;

import com.showcase.order.domain.model.Order;
import java.math.BigDecimal;
import java.time.Instant;

/** The order's stock is reserved: payment-service must charge its total. */
public record OrderPaymentRequestedEvent(Long orderId, Long customerId, BigDecimal amount, String currency,
                                         Instant occurredAt) {

    public static OrderPaymentRequestedEvent of(Order order, Instant occurredAt) {
        return new OrderPaymentRequestedEvent(order.getId(), order.getCustomerId(), order.getTotal(), Order.CURRENCY,
                occurredAt);
    }
}
