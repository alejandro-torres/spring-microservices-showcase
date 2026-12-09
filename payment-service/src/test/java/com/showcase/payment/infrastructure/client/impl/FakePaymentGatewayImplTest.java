package com.showcase.payment.infrastructure.client.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.showcase.common.domain.exception.InvalidRequestException;
import com.showcase.payment.application.client.GatewayPayment;
import com.showcase.payment.application.client.PaymentIntentCommand;
import com.showcase.payment.domain.exception.PaymentErrorCode;
import com.showcase.payment.domain.model.PaymentStatus;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FakePaymentGatewayImplTest {

    private final FakePaymentGatewayImpl gateway = new FakePaymentGatewayImpl();

    @Nested
    @DisplayName("createIntent")
    class CreateIntent {

        @Test
        @DisplayName("gives the same intent for the same idempotency key, and another for another order")
        void createIntent_shouldBeIdempotent() {
            // when
            GatewayPayment first = gateway.createIntent(PaymentIntentCommand.forOrder(7L, BigDecimal.TEN, "EUR"));
            GatewayPayment again = gateway.createIntent(PaymentIntentCommand.forOrder(7L, BigDecimal.TEN, "EUR"));
            GatewayPayment other = gateway.createIntent(PaymentIntentCommand.forOrder(8L, BigDecimal.TEN, "EUR"));

            // then
            assertThat(first.id()).startsWith("pi_fake_").isEqualTo(again.id()).isNotEqualTo(other.id());
            assertThat(first.status()).isEqualTo(PaymentStatus.REQUIRES_PAYMENT_METHOD);
            assertThat(gateway.provider()).isEqualTo("fake");
        }
    }

    @Nested
    @DisplayName("confirm")
    class Confirm {

        @ParameterizedTest
        @CsvSource(nullValues = "null", value = {
                "pm_card_visa, SUCCEEDED, null",
                "pm_card_mastercard, SUCCEEDED, null",
                "pm_card_chargeDeclined, FAILED, card_declined",
                "pm_card_chargeDeclinedInsufficientFunds, FAILED, insufficient_funds",
                "pm_card_chargeDeclinedExpiredCard, FAILED, expired_card",
                "pm_card_threeDSecure2Required, REQUIRES_ACTION, null"})
        @DisplayName("answers like Stripe for its test payment methods")
        void confirm_testPaymentMethod(String paymentMethod, PaymentStatus status, String failureCode) {
            // when
            GatewayPayment result = gateway.confirm("pi_fake_1", paymentMethod);

            // then
            assertThat(result).isEqualTo(new GatewayPayment("pi_fake_1", status, failureCode));
        }

        @Test
        @DisplayName("rejects an unknown payment method")
        void confirm_unknown_shouldThrow() {
            assertThatThrownBy(() -> gateway.confirm("pi_fake_1", "pm_unknown"))
                    .isInstanceOf(InvalidRequestException.class)
                    .hasFieldOrPropertyWithValue("errorCode", PaymentErrorCode.INVALID_PAYMENT_METHOD);
        }
    }

    @Nested
    @DisplayName("cancel and refund")
    class CancelAndRefund {

        @Test
        @DisplayName("cancelling answers CANCELLED and refunding does not fail")
        void cancelAndRefund_shouldSucceed() {
            assertThat(gateway.cancel("pi_fake_1").status()).isEqualTo(PaymentStatus.CANCELLED);
            gateway.refund("pi_fake_1", "refund-7");
        }
    }
}
