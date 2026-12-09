package com.showcase.payment.infrastructure.rest.dto.response;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A payment as the API shows it. The intent's client secret is never included: without a frontend it is not
 * needed, and whoever has it can confirm the payment.
 */
public record PaymentResponseDTO(
        Long id,
        Long orderId,
        Long customerId,
        BigDecimal amount,
        String currency,
        String status,
        String failureCode,
        String provider,
        String providerPaymentId,
        boolean active,
        Long version,
        Instant createdAt,
        Instant updatedAt) {
}
