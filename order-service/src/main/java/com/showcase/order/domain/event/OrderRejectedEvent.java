package com.showcase.order.domain.event;

import com.showcase.order.domain.model.Order;
import java.time.Instant;
import java.util.List;

/**
 * An order whose stock was reserved has been rejected because its payment failed: its stock must be returned
 * (saga compensation).
 */
public record OrderRejectedEvent(Long orderId, String reason, List<OrderEventLine> lines, Instant occurredAt) {

    public OrderRejectedEvent {
        lines = List.copyOf(lines);
    }

    public static OrderRejectedEvent of(Order order, Instant occurredAt) {
        return new OrderRejectedEvent(order.getId(), order.getRejectionReason(), OrderCreatedEvent.linesOf(order),
                occurredAt);
    }
}
