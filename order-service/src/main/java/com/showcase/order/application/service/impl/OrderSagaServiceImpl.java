package com.showcase.order.application.service.impl;

import com.showcase.common.domain.exception.ResourceNotFoundException;
import com.showcase.common.domain.messaging.ProcessedEventRegistry;
import com.showcase.events.EventTypes;
import com.showcase.order.application.metrics.OrderMetrics;
import com.showcase.order.application.service.OrderSagaService;
import com.showcase.order.domain.event.OrderPaymentRequestedEvent;
import com.showcase.order.domain.event.OrderRejectedEvent;
import com.showcase.order.domain.exception.OrderErrorCode;
import com.showcase.order.domain.messaging.OrderEventPublisher;
import com.showcase.order.domain.model.Order;
import com.showcase.order.domain.model.OrderStatus;
import com.showcase.order.domain.repository.OrderRepository;
import io.micrometer.observation.annotation.Observed;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moves an order through its saga. Registering the processed event, changing the status and storing the next
 * event in the outbox happen in the same transaction: if anything fails, the rollback also undoes the
 * registration and the retry processes it again.
 * <p>
 * An order that does not exist, or a stock answer for an order that is no longer PENDING, is a data error that
 * retrying will not fix: the domain exception sends the message straight to the DLQ for review. A payment answer
 * for an order that is no longer AWAITING_PAYMENT is expected, though: the customer may cancel the order while it
 * is being paid. payment-service then refunds the charge, so here it is only logged.
 */
@Service
@RequiredArgsConstructor
public class OrderSagaServiceImpl implements OrderSagaService {

    private static final Logger log = LoggerFactory.getLogger(OrderSagaServiceImpl.class);

    private final OrderRepository orderRepository;
    private final ProcessedEventRegistry processedEvents;
    private final OrderEventPublisher eventPublisher;
    private final OrderMetrics metrics;
    private final Clock clock;

    @Override
    @Transactional
    @Observed(name = "order.saga.stock-reserved", contextualName = "stock reserved")
    public void stockReserved(UUID eventId, Long orderId) {
        findNew(eventId, EventTypes.STOCK_RESERVED, orderId).ifPresent(order -> {
            Order saved = apply(order, Order::awaitPayment, EventTypes.STOCK_RESERVED);
            eventPublisher.publish(OrderPaymentRequestedEvent.of(saved, Instant.now(clock)));
        });
    }

    @Override
    @Transactional
    @Observed(name = "order.saga.stock-reservation-failed", contextualName = "stock reservation failed")
    public void stockReservationFailed(UUID eventId, Long orderId, String reason) {
        findNew(eventId, EventTypes.STOCK_RESERVATION_FAILED, orderId).ifPresent(order -> {
            apply(order, pending -> pending.reject(reason), EventTypes.STOCK_RESERVATION_FAILED);
            metrics.orderRejected(reason);
        });
    }

    @Override
    @Transactional
    @Observed(name = "order.saga.payment-completed", contextualName = "payment completed")
    public void paymentCompleted(UUID eventId, Long orderId) {
        findNew(eventId, EventTypes.PAYMENT_COMPLETED, orderId)
                .filter(order -> isAwaitingPayment(order, EventTypes.PAYMENT_COMPLETED))
                .ifPresent(order -> {
                    apply(order, Order::confirm, EventTypes.PAYMENT_COMPLETED);
                    metrics.orderConfirmed();
                });
    }

    /** The stock was already reserved: rejecting the order also asks product-service to return it. */
    @Override
    @Transactional
    @Observed(name = "order.saga.payment-failed", contextualName = "payment failed")
    public void paymentFailed(UUID eventId, Long orderId, String reason) {
        findNew(eventId, EventTypes.PAYMENT_FAILED, orderId)
                .filter(order -> isAwaitingPayment(order, EventTypes.PAYMENT_FAILED))
                .ifPresent(order -> {
                    Order saved = apply(order, awaiting -> awaiting.reject(reason), EventTypes.PAYMENT_FAILED);
                    eventPublisher.publish(OrderRejectedEvent.of(saved, Instant.now(clock)));
                    metrics.orderRejected(reason);
                });
    }

    /** @return the order, or empty if the event is a duplicate (already processed) */
    private Optional<Order> findNew(UUID eventId, String eventType, Long orderId) {
        if (!processedEvents.registerIfAbsent(eventId, eventType)) {
            log.info("Event {} ({}) already processed; ignoring the duplicate", eventId, eventType);
            return Optional.empty();
        }
        return Optional.of(orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(OrderErrorCode.ORDER_NOT_FOUND, orderId)));
    }

    private static boolean isAwaitingPayment(Order order, String eventType) {
        if (order.getStatus() == OrderStatus.AWAITING_PAYMENT) {
            return true;
        }
        if (order.getStatus() == OrderStatus.CANCELLED) {
            log.info("Order {} is CANCELLED: ignoring {} (payment-service settles the payment of a cancelled order)",
                    order.getId(), eventType);
        } else {
            log.warn("Order {} is {}: ignoring {}, which only an order awaiting payment expects", order.getId(),
                    order.getStatus(), eventType);
        }
        return false;
    }

    private Order apply(Order order, Consumer<Order> change, String eventType) {
        change.accept(order);
        Order saved = orderRepository.save(order);
        log.info("Order {} moves to {} because of event {}", saved.getId(), saved.getStatus(), eventType);
        return saved;
    }
}
