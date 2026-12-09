package com.showcase.payment.application.service.impl;

import static com.showcase.payment.testdata.PaymentMother.INTENT_ID;
import static com.showcase.payment.testdata.PaymentMother.ORDER_ID;
import static com.showcase.payment.testdata.PaymentMother.PAYMENT_ID;
import static com.showcase.payment.testdata.PaymentMother.awaitingPaymentMethod;
import static com.showcase.payment.testdata.PaymentMother.payment;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.showcase.common.domain.exception.BusinessRuleException;
import com.showcase.common.domain.exception.ResourceNotFoundException;
import com.showcase.common.domain.page.PageQuery;
import com.showcase.common.domain.page.PageResult;
import com.showcase.payment.application.client.GatewayPayment;
import com.showcase.payment.application.client.PaymentGateway;
import com.showcase.payment.application.service.PaymentWriter;
import com.showcase.payment.domain.exception.PaymentErrorCode;
import com.showcase.payment.domain.model.Payment;
import com.showcase.payment.domain.model.PaymentStatus;
import com.showcase.payment.domain.repository.PaymentRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentServiceImplTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private PaymentWriter paymentWriter;

    @Mock
    private PaymentGateway gateway;

    @InjectMocks
    private PaymentServiceImpl paymentService;

    @Nested
    @DisplayName("findById")
    class FindById {

        @Test
        @DisplayName("returns the active payment")
        void findById_existing_shouldReturn() {
            // given
            given(paymentRepository.findById(PAYMENT_ID)).willReturn(Optional.of(awaitingPaymentMethod()));

            // when / then
            assertThat(paymentService.findById(PAYMENT_ID).getId()).isEqualTo(PAYMENT_ID);
        }

        @Test
        @DisplayName("throws PAYMENT_NOT_FOUND if it does not exist")
        void findById_unknown_shouldThrow() {
            // given
            given(paymentRepository.findById(PAYMENT_ID)).willReturn(Optional.empty());

            // when / then
            assertThatThrownBy(() -> paymentService.findById(PAYMENT_ID))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasFieldOrPropertyWithValue("errorCode", PaymentErrorCode.PAYMENT_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("findByOrderId")
    class FindByOrderId {

        @Test
        @DisplayName("throws ORDER_PAYMENT_NOT_FOUND if the order has no payment yet")
        void findByOrderId_unknown_shouldThrow() {
            // given
            given(paymentRepository.findByOrderId(ORDER_ID)).willReturn(Optional.empty());

            // when / then
            assertThatThrownBy(() -> paymentService.findByOrderId(ORDER_ID))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasFieldOrPropertyWithValue("errorCode", PaymentErrorCode.ORDER_PAYMENT_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("findAll")
    class FindAll {

        @Test
        @DisplayName("delegates the filters and the page to the repository")
        void findAll_shouldDelegate() {
            // given
            PageQuery query = PageQuery.firstPage();
            PageResult<Payment> page = new PageResult<>(List.of(awaitingPaymentMethod()), 0, 10, 1, 1, true, true);
            given(paymentRepository.findAll(List.of(), query, false)).willReturn(page);

            // when / then
            assertThat(paymentService.findAll(List.of(), query, false)).isSameAs(page);
        }
    }

    @Nested
    @DisplayName("confirm")
    class Confirm {

        @Test
        @DisplayName("confirms the intent with the payment method and applies the gateway's answer")
        void confirm_awaiting_shouldApplyResult() {
            // given
            var charged = new GatewayPayment(INTENT_ID, PaymentStatus.SUCCEEDED, null);
            given(paymentRepository.findByOrderId(ORDER_ID)).willReturn(Optional.of(awaitingPaymentMethod()));
            given(gateway.confirm(INTENT_ID, "pm_card_visa")).willReturn(charged);
            given(paymentWriter.applyResult(PAYMENT_ID, charged)).willReturn(payment(PaymentStatus.SUCCEEDED));

            // when
            Payment payment = paymentService.confirm(ORDER_ID, "pm_card_visa");

            // then
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
            verify(paymentWriter).applyResult(PAYMENT_ID, charged);
        }

        @Test
        @DisplayName("rejects a payment that is not waiting for a payment method, without calling the gateway")
        void confirm_alreadyPaid_shouldThrow() {
            // given
            given(paymentRepository.findByOrderId(ORDER_ID)).willReturn(Optional.of(payment(PaymentStatus.SUCCEEDED)));

            // when / then
            assertThatThrownBy(() -> paymentService.confirm(ORDER_ID, "pm_card_visa"))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasFieldOrPropertyWithValue("errorCode", PaymentErrorCode.PAYMENT_NOT_CONFIRMABLE);
            verifyNoInteractions(gateway);
            verify(paymentWriter, never()).applyResult(any(), any());
        }
    }
}
