package com.showcase.events.payment;

/** The order has been charged: order-service confirms it. */
public record PaymentCompletedMessageDTO(Long orderId, Long paymentId) {
}
