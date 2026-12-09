package com.showcase.payment.application.service.impl;

import static com.showcase.payment.testdata.PaymentMother.AMOUNT;
import static com.showcase.payment.testdata.PaymentMother.CURRENCY;
import static com.showcase.payment.testdata.PaymentMother.CUSTOMER_ID;
import static com.showcase.payment.testdata.PaymentMother.INTENT_ID;
import static com.showcase.payment.testdata.PaymentMother.NOW;
import static com.showcase.payment.testdata.PaymentMother.ORDER_ID;
import static com.showcase.payment.testdata.PaymentMother.PAYMENT_ID;
import static com.showcase.payment.testdata.PaymentMother.awaitingPaymentMethod;
import static com.showcase.payment.testdata.PaymentMother.payment;
import static com.showcase.payment.testdata.PaymentMother.pending;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.showcase.common.domain.exception.ResourceNotFoundException;
import com.showcase.common.domain.messaging.ProcessedEventRegistry;
import com.showcase.payment.application.client.GatewayPayment;
import com.showcase.payment.application.metrics.PaymentMetrics;
import com.showcase.payment.application.service.CancellationPlan;
import com.showcase.payment.domain.event.PaymentCompletedEvent;
import com.showcase.payment.domain.event.PaymentFailedEvent;
import com.showcase.payment.domain.exception.PaymentErrorCode;
import com.showcase.payment.domain.messaging.PaymentEventPublisher;
import com.showcase.payment.domain.model.CancellationAction;
import com.showcase.payment.domain.model.Payment;
import com.showcase.payment.domain.model.PaymentStatus;
import com.showcase.payment.domain.repository.CancelledOrderRepository;
import com.showcase.payment.domain.repository.PaymentRepository;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentWriterImplTest {

    private static final UUID EVENT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private ProcessedEventRegistry processedEvents;

    @Mock
    private PaymentEventPublisher eventPublisher;

    @Mock
    private PaymentMetrics metrics;

    @Mock
    private CancelledOrderRepository cancelledOrders;

    private PaymentWriterImpl writer;

    @BeforeEach
    void setUp() {
        writer = new PaymentWriterImpl(paymentRepository, cancelledOrders, processedEvents, eventPublisher, metrics,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    /** The repository gives back what it is asked to save, as the real one does after the UPDATE. */
    private void saveReturnsItsArgument() {
        willAnswer(invocation -> invocation.getArgument(0)).given(paymentRepository).save(any());
    }

    @Nested
    @DisplayName("registerRequest")
    class RegisterRequest {

        @Test
        @DisplayName("registers the event and stores a PENDING payment")
        void registerRequest_new_shouldCreatePending() {
            // given
            given(processedEvents.registerIfAbsent(EVENT_ID, "order.payment-requested")).willReturn(true);
            given(paymentRepository.findByOrderId(ORDER_ID)).willReturn(Optional.empty());
            given(paymentRepository.save(any())).willReturn(pending());

            // when
            Payment payment = writer.registerRequest(EVENT_ID, ORDER_ID, CUSTOMER_ID, AMOUNT, CURRENCY);

            // then
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
            verify(metrics).paymentRequested();
            verify(metrics, never()).paymentCancelled();
        }

        @Test
        @DisplayName("creates the payment already CANCELLED when its order was cancelled first")
        void registerRequest_orderCancelledFirst_shouldCreateCancelled() {
            // given
            given(processedEvents.registerIfAbsent(EVENT_ID, "order.payment-requested")).willReturn(true);
            given(paymentRepository.findByOrderId(ORDER_ID)).willReturn(Optional.empty());
            given(cancelledOrders.isCancelled(ORDER_ID)).willReturn(true);
            saveReturnsItsArgument();

            // when
            Payment payment = writer.registerRequest(EVENT_ID, ORDER_ID, CUSTOMER_ID, AMOUNT, CURRENCY);

            // then
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CANCELLED);
            assertThat(payment.isOrderCancelled()).isTrue();
            verify(metrics).paymentRequested();
            verify(metrics).paymentCancelled();
        }

        @Test
        @DisplayName("a repeated event gives back the existing payment, so the caller can resume it")
        void registerRequest_duplicate_shouldReturnExisting() {
            // given
            given(processedEvents.registerIfAbsent(EVENT_ID, "order.payment-requested")).willReturn(false);
            given(paymentRepository.findByOrderId(ORDER_ID)).willReturn(Optional.of(pending()));

            // when
            Payment payment = writer.registerRequest(EVENT_ID, ORDER_ID, CUSTOMER_ID, AMOUNT, CURRENCY);

            // then
            assertThat(payment.getId()).isEqualTo(PAYMENT_ID);
            verify(paymentRepository, never()).save(any());
            verifyNoInteractions(metrics);
        }
    }

    @Nested
    @DisplayName("registerIntent")
    class RegisterIntent {

        @Test
        @DisplayName("stores the intent and waits for a payment method")
        void registerIntent_shouldStoreReference() {
            // given
            given(paymentRepository.findById(PAYMENT_ID)).willReturn(Optional.of(pending()));
            saveReturnsItsArgument();

            // when
            Payment payment = writer.registerIntent(PAYMENT_ID, "fake",
                    new GatewayPayment(INTENT_ID, PaymentStatus.REQUIRES_PAYMENT_METHOD, null));

            // then
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REQUIRES_PAYMENT_METHOD);
            assertThat(payment.getProviderPaymentId()).isEqualTo(INTENT_ID);
        }

        @Test
        @DisplayName("throws PAYMENT_NOT_FOUND for an unknown payment")
        void registerIntent_unknown_shouldThrow() {
            // given
            given(paymentRepository.findById(PAYMENT_ID)).willReturn(Optional.empty());

            // when / then
            assertThatThrownBy(() -> writer.registerIntent(PAYMENT_ID, "fake",
                    new GatewayPayment(INTENT_ID, PaymentStatus.REQUIRES_PAYMENT_METHOD, null)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasFieldOrPropertyWithValue("errorCode", PaymentErrorCode.PAYMENT_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("applyResult")
    class ApplyResult {

        @Test
        @DisplayName("a success publishes payment.completed")
        void applyResult_succeeded_shouldPublishCompleted() {
            // given
            given(paymentRepository.findById(PAYMENT_ID)).willReturn(Optional.of(awaitingPaymentMethod()));
            saveReturnsItsArgument();

            // when
            Payment payment = writer.applyResult(PAYMENT_ID, new GatewayPayment(INTENT_ID, PaymentStatus.SUCCEEDED,
                    null));

            // then
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
            verify(eventPublisher).publish(new PaymentCompletedEvent(PAYMENT_ID, ORDER_ID, NOW));
            verify(metrics).paymentSucceeded();
        }

        @Test
        @DisplayName("a declined card publishes payment.failed with the gateway's code")
        void applyResult_failed_shouldPublishFailed() {
            // given
            given(paymentRepository.findById(PAYMENT_ID)).willReturn(Optional.of(awaitingPaymentMethod()));
            saveReturnsItsArgument();

            // when
            writer.applyResult(PAYMENT_ID, new GatewayPayment(INTENT_ID, PaymentStatus.FAILED, "card_declined"));

            // then
            verify(eventPublisher).publish(new PaymentFailedEvent(PAYMENT_ID, ORDER_ID, "PAYMENT_FAILED",
                    "card_declined", NOW));
            verify(metrics).paymentFailed("card_declined");
        }

        @Test
        @DisplayName("a gateway cancellation of a live order publishes payment.failed")
        void applyResult_cancelled_shouldPublishFailed() {
            // given
            given(paymentRepository.findById(PAYMENT_ID)).willReturn(Optional.of(awaitingPaymentMethod()));
            saveReturnsItsArgument();

            // when
            writer.applyResult(PAYMENT_ID, new GatewayPayment(INTENT_ID, PaymentStatus.CANCELLED, null));

            // then
            verify(eventPublisher).publish(new PaymentFailedEvent(PAYMENT_ID, ORDER_ID, "PAYMENT_FAILED",
                    "canceled", NOW));
            verify(metrics).paymentCancelled();
        }

        @Test
        @DisplayName("a late answer the payment can no longer take is ignored: a cancellation after the charge")
        void applyResult_lateCancellationOfCharged_shouldKeepSucceeded() {
            // given
            given(paymentRepository.findById(PAYMENT_ID))
                    .willReturn(Optional.of(payment(PaymentStatus.SUCCEEDED, INTENT_ID, true)));

            // when
            Payment payment = writer.applyResult(PAYMENT_ID, new GatewayPayment(INTENT_ID, PaymentStatus.CANCELLED,
                    null));

            // then
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
            assertThat(payment.needsRefund()).isTrue();
            verify(paymentRepository, never()).save(any());
            verifyNoInteractions(eventPublisher, metrics);
        }

        @Test
        @DisplayName("an intermediate status (3-D Secure) publishes nothing")
        void applyResult_requiresAction_shouldNotPublish() {
            // given
            given(paymentRepository.findById(PAYMENT_ID)).willReturn(Optional.of(awaitingPaymentMethod()));
            saveReturnsItsArgument();

            // when
            Payment payment = writer.applyResult(PAYMENT_ID, new GatewayPayment(INTENT_ID,
                    PaymentStatus.REQUIRES_ACTION, null));

            // then
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REQUIRES_ACTION);
            verifyNoInteractions(eventPublisher, metrics);
        }

        @Test
        @DisplayName("a repeated answer changes nothing and publishes nothing")
        void applyResult_sameStatus_shouldDoNothing() {
            // given
            given(paymentRepository.findById(PAYMENT_ID)).willReturn(Optional.of(payment(PaymentStatus.SUCCEEDED)));

            // when
            writer.applyResult(PAYMENT_ID, new GatewayPayment(INTENT_ID, PaymentStatus.SUCCEEDED, null));

            // then
            verify(paymentRepository, never()).save(any());
            verifyNoInteractions(eventPublisher, metrics);
        }

        @Test
        @DisplayName("a success for a cancelled order is not announced: the order no longer waits for it")
        void applyResult_succeededForCancelledOrder_shouldNotPublish() {
            // given
            given(paymentRepository.findById(PAYMENT_ID))
                    .willReturn(Optional.of(payment(PaymentStatus.REQUIRES_PAYMENT_METHOD, INTENT_ID, true)));
            saveReturnsItsArgument();

            // when
            Payment payment = writer.applyResult(PAYMENT_ID, new GatewayPayment(INTENT_ID, PaymentStatus.SUCCEEDED,
                    null));

            // then
            assertThat(payment.needsRefund()).isTrue();
            verifyNoInteractions(eventPublisher);
        }
    }

    @Nested
    @DisplayName("registerOrderCancellation")
    class RegisterOrderCancellation {

        @Test
        @DisplayName("marks the payment and asks to cancel it at the gateway")
        void registerOrderCancellation_awaiting_shouldPlanCancel() {
            // given
            given(paymentRepository.findByOrderId(ORDER_ID)).willReturn(Optional.of(awaitingPaymentMethod()));
            saveReturnsItsArgument();

            // when
            CancellationPlan plan = writer.registerOrderCancellation(EVENT_ID, ORDER_ID);

            // then
            assertThat(plan.action()).isEqualTo(CancellationAction.CANCEL);
            assertThat(plan.payment().orElseThrow().isOrderCancelled()).isTrue();
            verify(processedEvents).registerIfAbsent(EVENT_ID, "order.cancelled");
            verifyNoInteractions(metrics);
        }

        @Test
        @DisplayName("cancels a payment without an intent right away")
        void registerOrderCancellation_pending_shouldCancelNow() {
            // given
            given(paymentRepository.findByOrderId(ORDER_ID)).willReturn(Optional.of(pending()));
            saveReturnsItsArgument();

            // when
            CancellationPlan plan = writer.registerOrderCancellation(EVENT_ID, ORDER_ID);

            // then
            assertThat(plan.action()).isEqualTo(CancellationAction.NONE);
            assertThat(plan.payment().orElseThrow().getStatus()).isEqualTo(PaymentStatus.CANCELLED);
            verify(metrics).paymentCancelled();
        }

        @Test
        @DisplayName("records the cancellation when the payment does not exist yet, with nothing to do at the gateway")
        void registerOrderCancellation_noPayment_shouldRecordCancelledOrder() {
            // given
            given(processedEvents.registerIfAbsent(EVENT_ID, "order.cancelled")).willReturn(true);
            given(paymentRepository.findByOrderId(ORDER_ID)).willReturn(Optional.empty());

            // when
            CancellationPlan plan = writer.registerOrderCancellation(EVENT_ID, ORDER_ID);

            // then
            assertThat(plan.payment()).isEmpty();
            assertThat(plan.action()).isEqualTo(CancellationAction.NONE);
            verify(cancelledOrders).register(ORDER_ID, NOW);
            verify(paymentRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("markRefunded")
    class MarkRefunded {

        @Test
        @DisplayName("moves a succeeded payment to REFUNDED")
        void markRefunded_succeeded_shouldRefund() {
            // given
            given(paymentRepository.findById(PAYMENT_ID)).willReturn(Optional.of(payment(PaymentStatus.SUCCEEDED)));
            saveReturnsItsArgument();

            // when
            Payment payment = writer.markRefunded(PAYMENT_ID);

            // then
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
            verify(metrics).paymentRefunded();
        }

        @Test
        @DisplayName("does nothing for an already refunded payment")
        void markRefunded_refunded_shouldDoNothing() {
            // given
            given(paymentRepository.findById(PAYMENT_ID)).willReturn(Optional.of(payment(PaymentStatus.REFUNDED)));

            // when
            writer.markRefunded(PAYMENT_ID);

            // then
            verify(paymentRepository, never()).save(any());
            verifyNoInteractions(metrics);
        }
    }
}
