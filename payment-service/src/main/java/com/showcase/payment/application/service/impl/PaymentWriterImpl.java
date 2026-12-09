package com.showcase.payment.application.service.impl;

import com.showcase.common.domain.exception.ResourceNotFoundException;
import com.showcase.common.domain.messaging.ProcessedEventRegistry;
import com.showcase.events.EventTypes;
import com.showcase.payment.application.client.GatewayPayment;
import com.showcase.payment.application.metrics.PaymentMetrics;
import com.showcase.payment.application.service.CancellationPlan;
import com.showcase.payment.application.service.PaymentWriter;
import com.showcase.payment.domain.event.PaymentCompletedEvent;
import com.showcase.payment.domain.event.PaymentFailedEvent;
import com.showcase.payment.domain.exception.PaymentErrorCode;
import com.showcase.payment.domain.messaging.PaymentEventPublisher;
import com.showcase.payment.domain.model.CancellationAction;
import com.showcase.payment.domain.model.Payment;
import com.showcase.payment.domain.model.PaymentStatus;
import com.showcase.payment.domain.repository.CancelledOrderRepository;
import com.showcase.payment.domain.repository.PaymentRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Each method is one short transaction: the change of the payment, its outbox event and the registration of the
 * processed event commit together or not at all. {@code timeout = 5}: the gateway calls are outside, so saving
 * should never take longer.
 */
@Service
@RequiredArgsConstructor
public class PaymentWriterImpl implements PaymentWriter {

    private static final Logger log = LoggerFactory.getLogger(PaymentWriterImpl.class);

    private final PaymentRepository paymentRepository;
    private final CancelledOrderRepository cancelledOrders;
    private final ProcessedEventRegistry processedEvents;
    private final PaymentEventPublisher eventPublisher;
    private final PaymentMetrics metrics;
    private final Clock clock;

    /**
     * A repeated event, or another event for the same order, gives back the existing payment: the caller looks
     * at its status to know whether the intent is still to be created (the gateway failed the first time).
     * <p>
     * If the order was cancelled before this request arrived, the payment is created already CANCELLED and no
     * intent is opened. SERIALIZABLE, like {@link #registerOrderCancellation}: each reads what the other writes
     * (the payment and the cancelled order), so if both run at once PostgreSQL aborts one and its message is
     * retried, instead of both missing each other.
     */
    @Override
    @Transactional(timeout = 5, isolation = Isolation.SERIALIZABLE)
    public Payment registerRequest(UUID eventId, Long orderId, Long customerId, BigDecimal amount,
                                   String currency) {
        if (!processedEvents.registerIfAbsent(eventId, EventTypes.ORDER_PAYMENT_REQUESTED)) {
            log.info("Event {} (order.payment-requested) already processed; resuming its payment", eventId);
        }
        return paymentRepository.findByOrderId(orderId).orElseGet(() -> {
            Payment payment = Payment.create(orderId, customerId, amount, currency);
            boolean orderCancelled = cancelledOrders.isCancelled(orderId);
            if (orderCancelled) {
                payment.cancelForOrder();
            }
            Payment saved = paymentRepository.save(payment);
            metrics.paymentRequested();
            if (orderCancelled) {
                metrics.paymentCancelled();
            }
            log.info("Payment {} of order {} stored: {} {} ({})", saved.getId(), orderId, amount, currency,
                    saved.getStatus());
            return saved;
        });
    }

    @Override
    @Transactional(timeout = 5)
    public Payment registerIntent(Long paymentId, String provider, GatewayPayment intent) {
        Payment payment = find(paymentId);
        payment.registerIntent(provider, intent.id());
        return paymentRepository.save(payment);
    }

    /**
     * Only a status change counts: the same answer applied twice (the confirmation's and, later, the webhook's)
     * publishes the event once.
     * <p>
     * An answer the payment can no longer take arrived late: another call settled it first (a cancellation that
     * loses the race against the customer's confirmation finds the payment SUCCEEDED). The payment keeps its
     * status and the caller decides with it (the cancellation refunds it); failing here would send the message to
     * the DLQ and leave the money charged.
     */
    @Override
    @Transactional(timeout = 5)
    public Payment applyResult(Long paymentId, GatewayPayment result) {
        Payment payment = find(paymentId);
        if (payment.getStatus() != result.status() && !payment.getStatus().canTransitionTo(result.status())) {
            log.warn("Payment {} of order {} is already {}: ignoring the late gateway answer {} for {}",
                    payment.getId(), payment.getOrderId(), payment.getStatus(), result.status(),
                    payment.getProviderPaymentId());
            return payment;
        }
        if (!payment.moveTo(result.status(), result.failureCode())) {
            return payment;
        }
        Payment saved = paymentRepository.save(payment);
        Instant now = Instant.now(clock);
        switch (saved.getStatus()) {
            case SUCCEEDED -> {
                metrics.paymentSucceeded();
                if (saved.shouldNotifyOrder()) {
                    eventPublisher.publish(new PaymentCompletedEvent(saved.getId(), saved.getOrderId(), now));
                }
            }
            case FAILED, CANCELLED -> {
                if (saved.getStatus() == PaymentStatus.FAILED) {
                    metrics.paymentFailed(saved.getFailureCode());
                } else {
                    metrics.paymentCancelled();
                }
                if (saved.shouldNotifyOrder()) {
                    eventPublisher.publish(new PaymentFailedEvent(saved.getId(), saved.getOrderId(),
                            Payment.REASON_FAILED, detailOf(saved), now));
                }
            }
            default -> log.info("Payment {} of order {} is {}: waiting for the gateway's final answer",
                    saved.getId(), saved.getOrderId(), saved.getStatus());
        }
        log.info("Payment {} of order {} moves to {}", saved.getId(), saved.getOrderId(), saved.getStatus());
        return saved;
    }

    /**
     * Unlike the other consumers, a repeated event is not skipped: marking the cancellation is idempotent, and
     * the plan must be worked out again when the gateway failed in the first attempt.
     * <p>
     * If the payment does not exist yet, the order was cancelled before {@code order.payment-requested} was
     * processed (they arrive by different queues): the cancellation is recorded so that the payment is created
     * already cancelled ({@link #registerRequest}).
     */
    @Override
    @Transactional(timeout = 5, isolation = Isolation.SERIALIZABLE)
    public CancellationPlan registerOrderCancellation(UUID eventId, Long orderId) {
        if (!processedEvents.registerIfAbsent(eventId, EventTypes.ORDER_CANCELLED)) {
            log.info("Event {} (order.cancelled) redelivered; working out its cancellation again", eventId);
        }
        Optional<Payment> found = paymentRepository.findByOrderId(orderId);
        if (found.isEmpty()) {
            cancelledOrders.register(orderId, Instant.now(clock));
            log.info("Order {} cancelled before its payment was requested; it will be created cancelled", orderId);
            return CancellationPlan.noPayment(orderId);
        }
        Payment payment = found.get();
        boolean wasPending = payment.getStatus() == PaymentStatus.PENDING;
        CancellationAction action = payment.cancelForOrder();
        Payment saved = paymentRepository.save(payment);
        if (wasPending) {
            metrics.paymentCancelled();
        }
        log.info("Order {} cancelled; its payment {} is {} and the gateway must do {}", orderId, saved.getId(),
                saved.getStatus(), action);
        return CancellationPlan.of(saved, action);
    }

    @Override
    @Transactional(timeout = 5)
    public Payment markRefunded(Long paymentId) {
        Payment payment = find(paymentId);
        if (!payment.moveTo(PaymentStatus.REFUNDED, null)) {
            return payment;
        }
        Payment saved = paymentRepository.save(payment);
        metrics.paymentRefunded();
        log.info("Payment {} of order {} refunded", saved.getId(), saved.getOrderId());
        return saved;
    }

    private Payment find(Long paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException(PaymentErrorCode.PAYMENT_NOT_FOUND, paymentId));
    }

    private static String detailOf(Payment payment) {
        return payment.getStatus() == PaymentStatus.CANCELLED ? "canceled" : payment.getFailureCode();
    }
}
