package com.showcase.events.order;

import java.util.List;

/**
 * An order whose stock was already reserved has been rejected (its payment failed or expired): product-service
 * returns the units of its lines to the stock. {@code reason} is a stable code ({@code PAYMENT_FAILED},
 * {@code PAYMENT_EXPIRED}).
 */
public record OrderRejectedMessageDTO(Long orderId, String reason, List<OrderLineMessageDTO> lines) {
}
