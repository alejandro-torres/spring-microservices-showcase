package com.showcase.payment.infrastructure.rest.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Pays an order with a payment method. Without a frontend, the card is one of Stripe's test payment methods
 * ({@code pm_card_visa}, {@code pm_card_chargeDeclined}...), the same that Stripe.js would create in a browser:
 * card numbers never reach this API.
 */
public record ConfirmPaymentRequestDTO(
        @NotBlank @Size(max = 100) @Pattern(regexp = "pm_[A-Za-z0-9_]+") String paymentMethodId) {
}
