package com.showcase.events.order;

import java.math.BigDecimal;

/**
 * The stock of the order is reserved and it is waiting to be paid: payment-service prepares the charge.
 * {@code amount} is the order total in {@code currency} (ISO 4217 code, e.g. {@code EUR}).
 */
public record OrderPaymentRequestedMessageDTO(Long orderId, Long customerId, BigDecimal amount, String currency) {
}
