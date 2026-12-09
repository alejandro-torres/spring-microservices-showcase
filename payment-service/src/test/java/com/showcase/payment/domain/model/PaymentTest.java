package com.showcase.payment.domain.model;

import static com.showcase.payment.testdata.PaymentMother.AMOUNT;
import static com.showcase.payment.testdata.PaymentMother.CURRENCY;
import static com.showcase.payment.testdata.PaymentMother.CUSTOMER_ID;
import static com.showcase.payment.testdata.PaymentMother.INTENT_ID;
import static com.showcase.payment.testdata.PaymentMother.ORDER_ID;
import static com.showcase.payment.testdata.PaymentMother.awaitingPaymentMethod;
import static com.showcase.payment.testdata.PaymentMother.payment;
import static com.showcase.payment.testdata.PaymentMother.pending;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.showcase.common.domain.exception.BusinessRuleException;
import com.showcase.common.domain.exception.InvalidRequestException;
import com.showcase.payment.domain.exception.PaymentErrorCode;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class PaymentTest {

    @Nested
    @DisplayName("create")
    class Create {

        @Test
        @DisplayName("creates an active PENDING payment without an intent")
        void create_valid_shouldBePending() {
            // when
            Payment payment = Payment.create(ORDER_ID, CUSTOMER_ID, AMOUNT, CURRENCY);

            // then
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
            assertThat(payment.getProviderPaymentId()).isNull();
            assertThat(payment.isActive()).isTrue();
            assertThat(payment.isOrderCancelled()).isFalse();
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(nullValues = "null", value = {
                "orderId, null, 3, 30.00, EUR",
                "orderId, 0, 3, 30.00, EUR",
                "customerId, 7, null, 30.00, EUR",
                "amount, 7, 3, 0, EUR",
                "amount, 7, 3, -1, EUR",
                "amount, 7, 3, 1.001, EUR",
                "amount, 7, 3, null, EUR",
                "currency, 7, 3, 30.00, eur",
                "currency, 7, 3, 30.00, EURO",
                "currency, 7, 3, 30.00, null"})
        @DisplayName("rejects invalid data naming the field")
        void create_invalid_shouldThrow(String field, Long orderId, Long customerId, BigDecimal amount,
                                        String currency) {
            assertThatThrownBy(() -> Payment.create(orderId, customerId, amount, currency))
                    .isInstanceOf(InvalidRequestException.class)
                    .hasFieldOrPropertyWithValue("errorCode", PaymentErrorCode.INVALID_PAYMENT_DATA)
                    .hasFieldOrPropertyWithValue("args", List.of(field));
        }
    }

    @Nested
    @DisplayName("registerIntent")
    class RegisterIntent {

        @Test
        @DisplayName("stores the gateway's reference and waits for a payment method")
        void registerIntent_pending_shouldRequirePaymentMethod() {
            // given
            Payment payment = pending();

            // when
            payment.registerIntent("fake", INTENT_ID);

            // then
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REQUIRES_PAYMENT_METHOD);
            assertThat(payment.getProvider()).isEqualTo("fake");
            assertThat(payment.getProviderPaymentId()).isEqualTo(INTENT_ID);
        }

        @Test
        @DisplayName("keeps a payment cancelled meanwhile CANCELLED, with the reference to cancel it at the gateway")
        void registerIntent_cancelled_shouldStayCancelled() {
            // given
            Payment payment = payment(PaymentStatus.CANCELLED, null, true);

            // when
            payment.registerIntent("fake", INTENT_ID);

            // then
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CANCELLED);
            assertThat(payment.getProviderPaymentId()).isEqualTo(INTENT_ID);
        }
    }

    @Nested
    @DisplayName("checkConfirmable")
    class CheckConfirmable {

        @Test
        @DisplayName("accepts a payment waiting for a payment method")
        void checkConfirmable_awaiting_shouldPass() {
            awaitingPaymentMethod().checkConfirmable();
        }

        @ParameterizedTest
        @EnumSource(value = PaymentStatus.class, names = "REQUIRES_PAYMENT_METHOD", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("rejects any other status")
        void checkConfirmable_otherStatus_shouldThrow(PaymentStatus status) {
            assertThatThrownBy(() -> payment(status).checkConfirmable())
                    .isInstanceOf(BusinessRuleException.class)
                    .hasFieldOrPropertyWithValue("errorCode", PaymentErrorCode.PAYMENT_NOT_CONFIRMABLE);
        }

        @Test
        @DisplayName("rejects a payment whose order was cancelled, reporting it as CANCELLED")
        void checkConfirmable_orderCancelled_shouldThrow() {
            assertThatThrownBy(() -> payment(PaymentStatus.REQUIRES_PAYMENT_METHOD, INTENT_ID, true)
                    .checkConfirmable())
                    .isInstanceOf(BusinessRuleException.class)
                    .hasFieldOrPropertyWithValue("args", List.of(1L, PaymentStatus.CANCELLED));
        }
    }

    @Nested
    @DisplayName("moveTo")
    class MoveTo {

        @Test
        @DisplayName("moves to the new status and stores the failure code")
        void moveTo_failed_shouldStoreCode() {
            // given
            Payment payment = awaitingPaymentMethod();

            // when
            boolean changed = payment.moveTo(PaymentStatus.FAILED, "card_declined");

            // then
            assertThat(changed).isTrue();
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
            assertThat(payment.getFailureCode()).isEqualTo("card_declined");
        }

        @Test
        @DisplayName("truncates a failure code longer than the column")
        void moveTo_longCode_shouldTruncate() {
            // given
            Payment payment = awaitingPaymentMethod();

            // when
            payment.moveTo(PaymentStatus.FAILED, "x".repeat(150));

            // then
            assertThat(payment.getFailureCode()).hasSize(Payment.MAX_FAILURE_CODE);
        }

        @Test
        @DisplayName("ignores the failure code when it does not fail")
        void moveTo_succeeded_shouldNotStoreCode() {
            // given
            Payment payment = awaitingPaymentMethod();

            // when
            payment.moveTo(PaymentStatus.SUCCEEDED, "ignored");

            // then
            assertThat(payment.getFailureCode()).isNull();
        }

        @Test
        @DisplayName("does nothing when the payment already has that status (a repeated answer)")
        void moveTo_sameStatus_shouldReturnFalse() {
            // given
            Payment payment = payment(PaymentStatus.SUCCEEDED);

            // when / then
            assertThat(payment.moveTo(PaymentStatus.SUCCEEDED, null)).isFalse();
        }

        @Test
        @DisplayName("rejects a transition the lifecycle does not allow")
        void moveTo_invalid_shouldThrow() {
            assertThatThrownBy(() -> payment(PaymentStatus.FAILED).moveTo(PaymentStatus.SUCCEEDED, null))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasFieldOrPropertyWithValue("errorCode", PaymentErrorCode.INVALID_STATUS_TRANSITION);
        }
    }

    @Nested
    @DisplayName("cancelForOrder")
    class CancelForOrder {

        @Test
        @DisplayName("cancels here a payment the gateway does not know yet")
        void cancelForOrder_pending_shouldCancelWithoutGateway() {
            // given
            Payment payment = pending();

            // when
            CancellationAction action = payment.cancelForOrder();

            // then
            assertThat(action).isEqualTo(CancellationAction.NONE);
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CANCELLED);
            assertThat(payment.isOrderCancelled()).isTrue();
        }

        @ParameterizedTest
        @CsvSource({
                "REQUIRES_PAYMENT_METHOD, CANCEL",
                "REQUIRES_ACTION, CANCEL",
                "SUCCEEDED, REFUND",
                "PROCESSING, NONE",
                "FAILED, NONE",
                "CANCELLED, NONE",
                "REFUNDED, NONE"})
        @DisplayName("tells what the gateway must do, without changing the status")
        void cancelForOrder_shouldReturnAction(PaymentStatus status, CancellationAction expected) {
            // given
            Payment payment = payment(status);

            // when
            CancellationAction action = payment.cancelForOrder();

            // then
            assertThat(action).isEqualTo(expected);
            assertThat(payment.getStatus()).isEqualTo(status);
            assertThat(payment.isOrderCancelled()).isTrue();
            assertThat(payment.shouldNotifyOrder()).isFalse();
        }
    }

    @Nested
    @DisplayName("needsRefund")
    class NeedsRefund {

        @Test
        @DisplayName("a charge for a cancelled order needs a refund")
        void needsRefund_succeededAndCancelled_shouldBeTrue() {
            assertThat(payment(PaymentStatus.SUCCEEDED, INTENT_ID, true).needsRefund()).isTrue();
        }

        @Test
        @DisplayName("a charge for a live order does not")
        void needsRefund_succeeded_shouldBeFalse() {
            assertThat(payment(PaymentStatus.SUCCEEDED).needsRefund()).isFalse();
        }

        @Test
        @DisplayName("nor an uncharged payment of a cancelled order")
        void needsRefund_cancelled_shouldBeFalse() {
            assertThat(payment(PaymentStatus.CANCELLED, INTENT_ID, true).needsRefund()).isFalse();
        }
    }

    @Nested
    @DisplayName("PaymentStatus")
    class Status {

        @ParameterizedTest
        @CsvSource({
                "PENDING, REQUIRES_PAYMENT_METHOD, true",
                "PENDING, CANCELLED, true",
                "PENDING, SUCCEEDED, false",
                "REQUIRES_PAYMENT_METHOD, SUCCEEDED, true",
                "REQUIRES_ACTION, PROCESSING, true",
                "PROCESSING, FAILED, true",
                "PROCESSING, CANCELLED, false",
                "SUCCEEDED, REFUNDED, true",
                "SUCCEEDED, CANCELLED, false",
                "REFUNDED, SUCCEEDED, false"})
        @DisplayName("allows only the transitions of the lifecycle")
        void canTransitionTo(PaymentStatus from, PaymentStatus to, boolean expected) {
            assertThat(from.canTransitionTo(to)).isEqualTo(expected);
        }
    }
}
