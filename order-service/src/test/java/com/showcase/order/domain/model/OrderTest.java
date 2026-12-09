package com.showcase.order.domain.model;

import static com.showcase.order.testdata.OrderMother.ADDRESS;
import static com.showcase.order.testdata.OrderMother.item;
import static com.showcase.order.testdata.OrderMother.order;
import static com.showcase.order.testdata.OrderMother.pending;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.showcase.common.domain.exception.BusinessRuleException;
import com.showcase.common.domain.exception.InvalidRequestException;
import com.showcase.order.domain.exception.OrderErrorCode;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OrderTest {

    @Nested
    @DisplayName("create")
    class Create {

        @Test
        @DisplayName("creates the pending order and computes the total from the lines")
        void create_shouldBePendingWithTotal() {
            var order = Order.create(3L, ADDRESS, List.of(item(10, "5.5", 2), item(11, "20", 1)));

            assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
            assertThat(order.getTotal()).isEqualByComparingTo("31.00");
            assertThat(order.getItems().getFirst().unitPrice()).isEqualTo(new BigDecimal("5.50"));
            assertThat(order.containsProduct(11L)).isTrue();
        }

        @Test
        @DisplayName("rejects an order with no lines or more than 20")
        void create_withInvalidItemCount_shouldThrow() {
            var tooMany = java.util.stream.LongStream.rangeClosed(1, 21).mapToObj(id -> item(id, "1", 1)).toList();

            assertThatThrownBy(() -> Order.create(3L, ADDRESS, List.of()))
                    .hasFieldOrPropertyWithValue("errorCode", OrderErrorCode.INVALID_ORDER_DATA);
            assertThatThrownBy(() -> Order.create(3L, ADDRESS, tooMany))
                    .hasFieldOrPropertyWithValue("errorCode", OrderErrorCode.INVALID_ORDER_DATA);
            assertThatThrownBy(() -> Order.create(3L, ADDRESS, null))
                    .isInstanceOf(InvalidRequestException.class);
        }

        @Test
        @DisplayName("rejects an order with no customer or address")
        void create_withoutCustomer_shouldThrow() {
            assertThatThrownBy(() -> Order.create(null, ADDRESS, List.of(item(1, "1", 1))))
                    .hasFieldOrPropertyWithValue("errorCode", OrderErrorCode.INVALID_ORDER_DATA);
            assertThatThrownBy(() -> Order.create(3L, null, List.of(item(1, "1", 1))))
                    .hasFieldOrPropertyWithValue("errorCode", OrderErrorCode.INVALID_ORDER_DATA);
        }

        @Test
        @DisplayName("rejects the same product in two lines")
        void create_withDuplicateProduct_shouldThrow() {
            assertThatThrownBy(() -> Order.create(3L, ADDRESS, List.of(item(10, "1", 1), item(10, "1", 2))))
                    .isInstanceOf(InvalidRequestException.class)
                    .hasFieldOrPropertyWithValue("errorCode", OrderErrorCode.DUPLICATE_ORDER_LINE);
        }

        @Test
        @DisplayName("a line needs a product, name, non-negative price and positive quantity")
        void orderItem_withInvalidData_shouldThrow() {
            assertThatThrownBy(() -> item(1, "-1", 1)).isInstanceOf(InvalidRequestException.class);
            assertThatThrownBy(() -> item(1, "1", 0)).isInstanceOf(InvalidRequestException.class);
            assertThatThrownBy(() -> OrderItem.of(null, "x", BigDecimal.ONE, 1))
                    .isInstanceOf(InvalidRequestException.class);
            assertThatThrownBy(() -> OrderItem.of(1L, null, BigDecimal.ONE, 1))
                    .isInstanceOf(InvalidRequestException.class);
            assertThatThrownBy(() -> OrderItem.of(1L, "x", null, 1)).isInstanceOf(InvalidRequestException.class);
        }
    }

    @Nested
    @DisplayName("changeShippingAddress")
    class ChangeShippingAddress {

        private final ShippingAddress newAddress = new ShippingAddress("High Street 5", "Sevilla", "41001", "ES");

        @ParameterizedTest(name = "{0}")
        @CsvSource({"PENDING", "AWAITING_PAYMENT", "CONFIRMED"})
        @DisplayName("changes the address of an open order without touching its lines")
        void changeShippingAddress_openOrder_shouldChangeAddress(OrderStatus status) {
            var order = order(status);

            order.changeShippingAddress(newAddress);

            assertThat(order.getShippingAddress()).isEqualTo(newAddress);
            assertThat(order.getTotal()).isEqualByComparingTo("30.00");
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource({"REJECTED", "CANCELLED"})
        @DisplayName("does not allow changing a closed order")
        void changeShippingAddress_closedOrder_shouldThrow(OrderStatus status) {
            var order = order(status);

            assertThatThrownBy(() -> order.changeShippingAddress(newAddress))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasFieldOrPropertyWithValue("errorCode", OrderErrorCode.ORDER_NOT_MODIFIABLE);
        }

        @Test
        @DisplayName("an address needs a street, city, postal code and 2-letter uppercase country")
        void shippingAddress_withInvalidData_shouldThrow() {
            assertThatThrownBy(() -> new ShippingAddress(" ", "Madrid", "28013", "ES"))
                    .isInstanceOf(InvalidRequestException.class)
                    .hasFieldOrPropertyWithValue("errorCode", OrderErrorCode.INVALID_ORDER_DATA);
            assertThatThrownBy(() -> new ShippingAddress("Main Street 1", "Madrid", "28013", "es"))
                    .isInstanceOf(InvalidRequestException.class);
            assertThatThrownBy(() -> new ShippingAddress("Main Street 1", null, "28013", "ES"))
                    .isInstanceOf(InvalidRequestException.class);
        }
    }

    @Nested
    @DisplayName("status changes")
    class StatusChanges {

        @ParameterizedTest(name = "{0} -> {1}: {2}")
        @CsvSource({
                "PENDING, AWAITING_PAYMENT, true", "PENDING, REJECTED, true", "PENDING, CONFIRMED, false",
                "PENDING, CANCELLED, false", "AWAITING_PAYMENT, CONFIRMED, true", "AWAITING_PAYMENT, REJECTED, true",
                "AWAITING_PAYMENT, CANCELLED, true", "AWAITING_PAYMENT, PENDING, false",
                "CONFIRMED, CANCELLED, true", "CONFIRMED, REJECTED, false", "CONFIRMED, PENDING, false",
                "REJECTED, CANCELLED, false", "CANCELLED, CONFIRMED, false"})
        @DisplayName("only the lifecycle transitions are allowed")
        void canTransitionTo_shouldFollowLifecycle(OrderStatus from, OrderStatus to, boolean allowed) {
            assertThat(from.canTransitionTo(to)).isEqualTo(allowed);
        }

        @Test
        @DisplayName("awaitPayment, confirm and cancel change the status; reject also stores the reason")
        void transitions_shouldChangeStatus() {
            var confirmed = pending();
            var unpaid = pending();
            var rejected = pending();
            confirmed.awaitPayment();
            confirmed.confirm();
            unpaid.awaitPayment();
            rejected.reject("INSUFFICIENT_STOCK");

            assertThat(confirmed.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
            assertThat(unpaid.getStatus()).isEqualTo(OrderStatus.AWAITING_PAYMENT);
            assertThat(rejected.getStatus()).isEqualTo(OrderStatus.REJECTED);
            assertThat(rejected.getRejectionReason()).isEqualTo("INSUFFICIENT_STOCK");

            confirmed.cancel();
            unpaid.cancel();

            assertThat(confirmed.getStatus()).isEqualTo(OrderStatus.CANCELLED);
            assertThat(unpaid.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        }

        @Test
        @DisplayName("an order waiting for its payment is rejected when the payment fails")
        void reject_awaitingPayment_shouldReject() {
            var order = order(OrderStatus.AWAITING_PAYMENT);

            order.reject("PAYMENT_FAILED");

            assertThat(order.getStatus()).isEqualTo(OrderStatus.REJECTED);
            assertThat(order.getRejectionReason()).isEqualTo("PAYMENT_FAILED");
        }

        @Test
        @DisplayName("a rejection reason that is too long is trimmed to 100 characters")
        void reject_withLongReason_shouldTruncate() {
            var order = pending();

            order.reject("X".repeat(150));

            assertThat(order.getRejectionReason()).hasSize(Order.MAX_REASON);
        }

        @Test
        @DisplayName("an already confirmed order cannot be rejected")
        void reject_confirmed_shouldThrow() {
            assertThatThrownBy(() -> order(OrderStatus.CONFIRMED).reject("INSUFFICIENT_STOCK"))
                    .hasFieldOrPropertyWithValue("errorCode", OrderErrorCode.INVALID_STATUS_TRANSITION);
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource({"PENDING", "REJECTED", "CANCELLED"})
        @DisplayName("only an order awaiting payment or confirmed is cancelled: a pending one is reserving stock")
        void cancel_notConfirmed_shouldThrowNotCancellable(OrderStatus status) {
            assertThatThrownBy(() -> order(status).cancel())
                    .isInstanceOf(BusinessRuleException.class)
                    .hasFieldOrPropertyWithValue("errorCode", OrderErrorCode.ORDER_NOT_CANCELLABLE);
        }

        @Test
        @DisplayName("only orders in a final status are deleted")
        void deactivate_shouldRequireFinalStatus() {
            var cancelled = order(OrderStatus.CANCELLED);
            cancelled.deactivate();

            assertThat(cancelled.isActive()).isFalse();
            assertThatThrownBy(() -> pending().deactivate())
                    .hasFieldOrPropertyWithValue("errorCode", OrderErrorCode.ORDER_NOT_DELETABLE);
        }

        @Test
        @DisplayName("the order's lines cannot be modified from outside")
        void items_shouldBeImmutable() {
            var items = pending().getItems();

            assertThatThrownBy(() -> items.add(item(1, "1", 1))).isInstanceOf(UnsupportedOperationException.class);
            assertThat(Collections.unmodifiableList(items)).hasSize(2);
        }
    }
}
