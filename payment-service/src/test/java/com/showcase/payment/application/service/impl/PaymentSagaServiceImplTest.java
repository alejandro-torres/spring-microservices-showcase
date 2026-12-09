package com.showcase.payment.application.service.impl;

import static com.showcase.payment.testdata.PaymentMother.AMOUNT;
import static com.showcase.payment.testdata.PaymentMother.CURRENCY;
import static com.showcase.payment.testdata.PaymentMother.CUSTOMER_ID;
import static com.showcase.payment.testdata.PaymentMother.INTENT_ID;
import static com.showcase.payment.testdata.PaymentMother.ORDER_ID;
import static com.showcase.payment.testdata.PaymentMother.PAYMENT_ID;
import static com.showcase.payment.testdata.PaymentMother.awaitingPaymentMethod;
import static com.showcase.payment.testdata.PaymentMother.payment;
import static com.showcase.payment.testdata.PaymentMother.pending;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.showcase.common.domain.exception.ExternalServiceException;
import com.showcase.payment.application.client.GatewayPayment;
import com.showcase.payment.application.client.PaymentGateway;
import com.showcase.payment.application.client.PaymentIntentCommand;
import com.showcase.payment.application.service.CancellationPlan;
import com.showcase.payment.application.service.PaymentWriter;
import com.showcase.payment.domain.exception.PaymentErrorCode;
import com.showcase.payment.domain.model.CancellationAction;
import com.showcase.payment.domain.model.PaymentStatus;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentSagaServiceImplTest {

    private static final UUID EVENT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final GatewayPayment INTENT =
            new GatewayPayment(INTENT_ID, PaymentStatus.REQUIRES_PAYMENT_METHOD, null);

    @Mock
    private PaymentWriter paymentWriter;

    @Mock
    private PaymentGateway gateway;

    @InjectMocks
    private PaymentSagaServiceImpl sagaService;

    @Nested
    @DisplayName("requestPayment")
    class RequestPayment {

        @Test
        @DisplayName("stores the payment, creates its intent with the order's idempotency key and saves it")
        void requestPayment_new_shouldCreateIntent() {
            // given
            given(paymentWriter.registerRequest(EVENT_ID, ORDER_ID, CUSTOMER_ID, AMOUNT, CURRENCY))
                    .willReturn(pending());
            given(gateway.createIntent(new PaymentIntentCommand(ORDER_ID, AMOUNT, CURRENCY, "intent-7")))
                    .willReturn(INTENT);
            given(gateway.provider()).willReturn("fake");
            given(paymentWriter.registerIntent(PAYMENT_ID, "fake", INTENT)).willReturn(awaitingPaymentMethod());

            // when
            sagaService.requestPayment(EVENT_ID, ORDER_ID, CUSTOMER_ID, AMOUNT, CURRENCY);

            // then
            verify(paymentWriter).registerIntent(PAYMENT_ID, "fake", INTENT);
            verify(gateway, never()).cancel(anyString());
        }

        @Test
        @DisplayName("does not call the gateway again for a payment that already has its intent")
        void requestPayment_alreadyCreated_shouldSkipGateway() {
            // given
            given(paymentWriter.registerRequest(EVENT_ID, ORDER_ID, CUSTOMER_ID, AMOUNT, CURRENCY))
                    .willReturn(awaitingPaymentMethod());

            // when
            sagaService.requestPayment(EVENT_ID, ORDER_ID, CUSTOMER_ID, AMOUNT, CURRENCY);

            // then
            verifyNoInteractions(gateway);
        }

        @Test
        @DisplayName("cancels the new intent if the order was cancelled while it was being created")
        void requestPayment_cancelledMeanwhile_shouldCancelIntent() {
            // given
            given(paymentWriter.registerRequest(EVENT_ID, ORDER_ID, CUSTOMER_ID, AMOUNT, CURRENCY))
                    .willReturn(pending());
            given(gateway.createIntent(any())).willReturn(INTENT);
            given(gateway.provider()).willReturn("fake");
            given(paymentWriter.registerIntent(PAYMENT_ID, "fake", INTENT))
                    .willReturn(payment(PaymentStatus.CANCELLED, INTENT_ID, true));

            // when
            sagaService.requestPayment(EVENT_ID, ORDER_ID, CUSTOMER_ID, AMOUNT, CURRENCY);

            // then
            verify(gateway).cancel(INTENT_ID);
        }

        @Test
        @DisplayName("lets a gateway failure go up (the message is retried) without saving an intent")
        void requestPayment_gatewayDown_shouldThrow() {
            // given
            given(paymentWriter.registerRequest(EVENT_ID, ORDER_ID, CUSTOMER_ID, AMOUNT, CURRENCY))
                    .willReturn(pending());
            given(gateway.createIntent(any()))
                    .willThrow(new ExternalServiceException(PaymentErrorCode.PAYMENT_GATEWAY_UNAVAILABLE));

            // when / then
            assertThatThrownBy(() -> sagaService.requestPayment(EVENT_ID, ORDER_ID, CUSTOMER_ID, AMOUNT, CURRENCY))
                    .isInstanceOf(ExternalServiceException.class);
            verify(paymentWriter, never()).registerIntent(any(), any(), any());
        }
    }

    @Nested
    @DisplayName("cancelForOrder")
    class CancelForOrder {

        @Test
        @DisplayName("cancels a payment that was waiting for the customer at the gateway")
        void cancelForOrder_awaiting_shouldCancelAtGateway() {
            // given
            var cancelling = payment(PaymentStatus.REQUIRES_PAYMENT_METHOD, INTENT_ID, true);
            var cancelled = new GatewayPayment(INTENT_ID, PaymentStatus.CANCELLED, null);
            given(paymentWriter.registerOrderCancellation(EVENT_ID, ORDER_ID))
                    .willReturn(CancellationPlan.of(cancelling, CancellationAction.CANCEL));
            given(gateway.cancel(INTENT_ID)).willReturn(cancelled);
            given(paymentWriter.applyResult(PAYMENT_ID, cancelled))
                    .willReturn(payment(PaymentStatus.CANCELLED, INTENT_ID, true));

            // when
            sagaService.cancelForOrder(EVENT_ID, ORDER_ID);

            // then
            verify(gateway, never()).refund(anyString(), anyString());
            verify(paymentWriter, never()).markRefunded(any());
        }

        @Test
        @DisplayName("refunds it when the customer paid while the order was being cancelled")
        void cancelForOrder_paidMeanwhile_shouldRefund() {
            // given: the confirmation stored SUCCEEDED first, so the writer ignores the late cancellation
            var cancelling = payment(PaymentStatus.REQUIRES_PAYMENT_METHOD, INTENT_ID, true);
            var cancelled = new GatewayPayment(INTENT_ID, PaymentStatus.CANCELLED, null);
            given(paymentWriter.registerOrderCancellation(EVENT_ID, ORDER_ID))
                    .willReturn(CancellationPlan.of(cancelling, CancellationAction.CANCEL));
            given(gateway.cancel(INTENT_ID)).willReturn(cancelled);
            given(paymentWriter.applyResult(PAYMENT_ID, cancelled))
                    .willReturn(payment(PaymentStatus.SUCCEEDED, INTENT_ID, true));

            // when
            sagaService.cancelForOrder(EVENT_ID, ORDER_ID);

            // then
            verify(gateway).refund(INTENT_ID, "refund-7");
            verify(paymentWriter).markRefunded(PAYMENT_ID);
        }

        @Test
        @DisplayName("refunds a payment that was already charged")
        void cancelForOrder_succeeded_shouldRefund() {
            // given
            given(paymentWriter.registerOrderCancellation(EVENT_ID, ORDER_ID)).willReturn(CancellationPlan.of(
                    payment(PaymentStatus.SUCCEEDED, INTENT_ID, true), CancellationAction.REFUND));

            // when
            sagaService.cancelForOrder(EVENT_ID, ORDER_ID);

            // then
            verify(gateway).refund(INTENT_ID, "refund-7");
            verify(paymentWriter).markRefunded(PAYMENT_ID);
        }

        @Test
        @DisplayName("does nothing at the gateway when there is nothing to undo")
        void cancelForOrder_none_shouldNotCallGateway() {
            // given
            given(paymentWriter.registerOrderCancellation(EVENT_ID, ORDER_ID)).willReturn(CancellationPlan.of(
                    payment(PaymentStatus.FAILED, INTENT_ID, true), CancellationAction.NONE));

            // when
            sagaService.cancelForOrder(EVENT_ID, ORDER_ID);

            // then
            verifyNoInteractions(gateway);
        }

        @Test
        @DisplayName("does nothing at the gateway when the order was cancelled before its payment existed")
        void cancelForOrder_noPayment_shouldNotCallGateway() {
            // given
            given(paymentWriter.registerOrderCancellation(EVENT_ID, ORDER_ID))
                    .willReturn(CancellationPlan.noPayment(ORDER_ID));

            // when
            sagaService.cancelForOrder(EVENT_ID, ORDER_ID);

            // then
            verifyNoInteractions(gateway);
            verify(paymentWriter, never()).markRefunded(any());
        }
    }
}
