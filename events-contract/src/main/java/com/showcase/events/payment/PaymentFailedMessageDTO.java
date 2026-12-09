package com.showcase.events.payment;

/**
 * The order could not be charged: order-service rejects it and its stock is released. {@code reason} is a stable
 * code ({@code PAYMENT_FAILED}, {@code PAYMENT_EXPIRED}) and {@code detail} the gateway's code when there is one
 * (e.g. {@code card_declined}).
 */
public record PaymentFailedMessageDTO(Long orderId, Long paymentId, String reason, String detail) {
}
