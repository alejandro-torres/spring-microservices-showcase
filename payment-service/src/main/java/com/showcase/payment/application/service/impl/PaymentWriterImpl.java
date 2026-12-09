package com.showcase.payment.application.service.impl;

import com.showcase.common.domain.exception.ConflictException;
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
import com.showcase.payment.domain.repository.PaymentRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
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
    private final ProcessedEventRegistry processedEvents;
    private final PaymentEventPublisher eventPublisher;
    private final PaymentMetrics metrics;
    private final Clock clock;

    /**
     * A repeated event, or another event for the same order, gives back the existing payment: the caller looks
     * at its status to know whether the intent is still to be created (the gateway failed the first time).
     */
    @Override
    @Transactional(timeout = 5)
    public Payment registerRequest(UUID eventId, Long orderId, Long customerId, BigDecimal amount,
                                   String currency) {
        if (!processedEvents.registerIfAbsent(eventId, EventTypes.ORDER_PAYMENT_REQUESTED)) {
            log.info("Event {} (order.payment-requested) already processed; resuming its payment", eventId);
        }
        return paymentRepository.findByOrderId(orderId).orElseGet(() -> {
            Payment saved = paymentRepository.save(Payment.create(orderId, customerId, amount, currency));
            metrics.paymentRequested();
            log.info("Payment {} of order {} stored: {} {}", saved.getId(), orderId, amount, currency);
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
     */
    @Override
    @Transactional(timeout = 5)
    public Payment applyResult(Long paymentId, GatewayPayment result) {
        Payment payment = find(paymentId);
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
            default -> {
                // REQUIRES_ACTION or PROCESSING: the result is not known yet.
            }
        }
        log.info("Payment {} of order {} moves to {}", saved.getId(), saved.getOrderId(), saved.getStatus());
        return saved;
    }

    /**
     * Unlike the other consumers, a repeated event is not skipped: marking the cancellation is idempotent, and
     * the plan must be worked out again when the gateway failed in the first attempt.
     * <p>
     * If the payment does not exist yet, the order was cancelled before {@code order.payment-requested} was
     * processed (they arrive by different queues): {@code PAYMENT_NOT_YET_REQUESTED} rolls back and the message
     * is retried until the payment exists.
     */
    @Override
    @Transactional(timeout = 5)
    public CancellationPlan registerOrderCancellation(UUID eventId, Long orderId) {
        processedEvents.registerIfAbsent(eventId, EventTypes.ORDER_CANCELLED);
        Payment payment = paymentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new ConflictException(PaymentErrorCode.PAYMENT_NOT_YET_REQUESTED, orderId));
        boolean wasPending = payment.getStatus() == PaymentStatus.PENDING;
        CancellationAction action = payment.cancelForOrder();
        Payment saved = paymentRepository.save(payment);
        if (wasPending) {
            metrics.paymentCancelled();
        }
        log.info("Order {} cancelled; its payment {} is {} and the gateway must do {}", orderId, saved.getId(),
                saved.getStatus(), action);
        return new CancellationPlan(saved, action);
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
