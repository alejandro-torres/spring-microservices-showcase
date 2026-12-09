package com.showcase.order.application.service.impl;

import static com.showcase.order.testdata.OrderMother.order;
import static com.showcase.order.testdata.OrderMother.pending;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.showcase.common.domain.exception.BusinessRuleException;
import com.showcase.common.domain.exception.ResourceNotFoundException;
import com.showcase.common.domain.messaging.ProcessedEventRegistry;
import com.showcase.order.application.metrics.OrderMetrics;
import com.showcase.order.domain.event.OrderEventLine;
import com.showcase.order.domain.event.OrderPaymentRequestedEvent;
import com.showcase.order.domain.event.OrderRejectedEvent;
import com.showcase.order.domain.exception.OrderErrorCode;
import com.showcase.order.domain.messaging.OrderEventPublisher;
import com.showcase.order.domain.model.Order;
import com.showcase.order.domain.model.OrderStatus;
import com.showcase.order.domain.repository.OrderRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrderSagaServiceImplTest {

    private static final UUID EVENT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private ProcessedEventRegistry processedEvents;

    @Mock
    private OrderEventPublisher eventPublisher;

    @Mock
    private OrderMetrics metrics;

    private OrderSagaServiceImpl sagaService;

    @BeforeEach
    void setUp() {
        sagaService = new OrderSagaServiceImpl(orderRepository, processedEvents, eventPublisher, metrics,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private void saveReturnsItsArgument() {
        willAnswer(invocation -> invocation.getArgument(0)).given(orderRepository).save(any());
    }

    private Order savedOrder() {
        var captor = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(captor.capture());
        return captor.getValue();
    }

    @Nested
    @DisplayName("stockReserved")
    class StockReserved {

        @Test
        @DisplayName("moves the pending order to AWAITING_PAYMENT and requests its payment in euros")
        void stockReserved_pending_shouldRequestPayment() {
            // given
            given(processedEvents.registerIfAbsent(EVENT_ID, "stock.reserved")).willReturn(true);
            given(orderRepository.findById(1L)).willReturn(Optional.of(pending()));
            saveReturnsItsArgument();

            // when
            sagaService.stockReserved(EVENT_ID, 1L);

            // then
            assertThat(savedOrder().getStatus()).isEqualTo(OrderStatus.AWAITING_PAYMENT);
            verify(eventPublisher).publish(new OrderPaymentRequestedEvent(1L, 3L, new BigDecimal("30.00"), "EUR",
                    NOW));
            verifyNoInteractions(metrics);
        }

        @Test
        @DisplayName("ignores a duplicate event without touching the order")
        void stockReserved_duplicate_shouldDoNothing() {
            // given
            given(processedEvents.registerIfAbsent(EVENT_ID, "stock.reserved")).willReturn(false);

            // when
            sagaService.stockReserved(EVENT_ID, 1L);

            // then
            verifyNoInteractions(orderRepository, eventPublisher, metrics);
        }

        @Test
        @DisplayName("throws ORDER_NOT_FOUND if the order does not exist (the message will go to the DLQ)")
        void stockReserved_unknownOrder_shouldThrow() {
            // given
            given(processedEvents.registerIfAbsent(EVENT_ID, "stock.reserved")).willReturn(true);
            given(orderRepository.findById(1L)).willReturn(Optional.empty());

            // when / then
            assertThatThrownBy(() -> sagaService.stockReserved(EVENT_ID, 1L))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasFieldOrPropertyWithValue("errorCode", OrderErrorCode.ORDER_NOT_FOUND);
        }

        @Test
        @DisplayName("throws INVALID_STATUS_TRANSITION if the order is no longer pending and saves nothing")
        void stockReserved_rejectedOrder_shouldThrow() {
            // given
            given(processedEvents.registerIfAbsent(EVENT_ID, "stock.reserved")).willReturn(true);
            given(orderRepository.findById(1L)).willReturn(Optional.of(order(OrderStatus.REJECTED)));

            // when / then
            assertThatThrownBy(() -> sagaService.stockReserved(EVENT_ID, 1L))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasFieldOrPropertyWithValue("errorCode", OrderErrorCode.INVALID_STATUS_TRANSITION);
            verify(orderRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }
    }

    @Nested
    @DisplayName("stockReservationFailed")
    class StockReservationFailed {

        @Test
        @DisplayName("moves the order to REJECTED with product-service's reason, with no stock to release")
        void stockReservationFailed_pending_shouldReject() {
            // given
            given(processedEvents.registerIfAbsent(EVENT_ID, "stock.reservation-failed")).willReturn(true);
            given(orderRepository.findById(1L)).willReturn(Optional.of(pending()));
            saveReturnsItsArgument();

            // when
            sagaService.stockReservationFailed(EVENT_ID, 1L, "INSUFFICIENT_STOCK");

            // then
            Order saved = savedOrder();
            assertThat(saved.getStatus()).isEqualTo(OrderStatus.REJECTED);
            assertThat(saved.getRejectionReason()).isEqualTo("INSUFFICIENT_STOCK");
            verify(metrics).orderRejected("INSUFFICIENT_STOCK");
            verifyNoInteractions(eventPublisher);
        }

        @Test
        @DisplayName("ignores a duplicate event")
        void stockReservationFailed_duplicate_shouldDoNothing() {
            // given
            given(processedEvents.registerIfAbsent(EVENT_ID, "stock.reservation-failed")).willReturn(false);

            // when
            sagaService.stockReservationFailed(EVENT_ID, 1L, "INSUFFICIENT_STOCK");

            // then
            verifyNoInteractions(orderRepository, metrics);
        }
    }

    @Nested
    @DisplayName("paymentCompleted")
    class PaymentCompleted {

        @Test
        @DisplayName("confirms the order waiting for its payment")
        void paymentCompleted_awaiting_shouldConfirm() {
            // given
            given(processedEvents.registerIfAbsent(EVENT_ID, "payment.completed")).willReturn(true);
            given(orderRepository.findById(1L)).willReturn(Optional.of(order(OrderStatus.AWAITING_PAYMENT)));
            saveReturnsItsArgument();

            // when
            sagaService.paymentCompleted(EVENT_ID, 1L);

            // then
            assertThat(savedOrder().getStatus()).isEqualTo(OrderStatus.CONFIRMED);
            verify(metrics).orderConfirmed();
            verifyNoInteractions(eventPublisher);
        }

        @ParameterizedTest
        @EnumSource(value = OrderStatus.class, names = "AWAITING_PAYMENT", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("ignores the payment of an order that no longer waits for it (payment-service refunds it)")
        void paymentCompleted_notAwaiting_shouldIgnore(OrderStatus status) {
            // given
            given(processedEvents.registerIfAbsent(EVENT_ID, "payment.completed")).willReturn(true);
            given(orderRepository.findById(1L)).willReturn(Optional.of(order(status)));

            // when
            sagaService.paymentCompleted(EVENT_ID, 1L);

            // then
            verify(orderRepository, never()).save(any());
            verifyNoInteractions(metrics, eventPublisher);
        }
    }

    @Nested
    @DisplayName("paymentFailed")
    class PaymentFailed {

        @Test
        @DisplayName("rejects the order and asks product-service to return its stock")
        void paymentFailed_awaiting_shouldRejectAndReleaseStock() {
            // given
            given(processedEvents.registerIfAbsent(EVENT_ID, "payment.failed")).willReturn(true);
            given(orderRepository.findById(1L)).willReturn(Optional.of(order(OrderStatus.AWAITING_PAYMENT)));
            saveReturnsItsArgument();

            // when
            sagaService.paymentFailed(EVENT_ID, 1L, "PAYMENT_FAILED");

            // then
            Order saved = savedOrder();
            assertThat(saved.getStatus()).isEqualTo(OrderStatus.REJECTED);
            assertThat(saved.getRejectionReason()).isEqualTo("PAYMENT_FAILED");
            verify(eventPublisher).publish(new OrderRejectedEvent(1L, "PAYMENT_FAILED",
                    List.of(new OrderEventLine(10L, 2), new OrderEventLine(11L, 1)), NOW));
            verify(metrics).orderRejected("PAYMENT_FAILED");
        }

        @Test
        @DisplayName("ignores the failure for an order that was cancelled meanwhile")
        void paymentFailed_cancelled_shouldIgnore() {
            // given
            given(processedEvents.registerIfAbsent(EVENT_ID, "payment.failed")).willReturn(true);
            given(orderRepository.findById(1L)).willReturn(Optional.of(order(OrderStatus.CANCELLED)));

            // when
            sagaService.paymentFailed(EVENT_ID, 1L, "PAYMENT_FAILED");

            // then
            verify(orderRepository, never()).save(any());
            verifyNoInteractions(eventPublisher, metrics);
        }

        @Test
        @DisplayName("ignores a duplicate event")
        void paymentFailed_duplicate_shouldDoNothing() {
            // given
            given(processedEvents.registerIfAbsent(EVENT_ID, "payment.failed")).willReturn(false);

            // when
            sagaService.paymentFailed(EVENT_ID, 1L, "PAYMENT_FAILED");

            // then
            verifyNoInteractions(orderRepository, eventPublisher, metrics);
        }
    }
}
