package com.showcase.payment.application.service.impl;

import com.showcase.payment.application.client.GatewayPayment;
import com.showcase.payment.application.client.PaymentGateway;
import com.showcase.payment.application.client.PaymentIntentCommand;
import com.showcase.payment.application.service.CancellationPlan;
import com.showcase.payment.application.service.PaymentSagaService;
import com.showcase.payment.application.service.PaymentWriter;
import com.showcase.payment.domain.model.Payment;
import com.showcase.payment.domain.model.PaymentStatus;
import io.micrometer.observation.annotation.Observed;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Never a gateway call inside a transaction: the gateway can take seconds, and holding a database connection
 * (and the locks of the rows) that long would block the rest of the service. Each operation is
 * <b>save → call the gateway → save the answer</b>, with {@link PaymentWriter} doing the short transactions.
 * <p>
 * If the service dies or the gateway fails between both saves, the message is retried and the payment's status
 * says where to resume; the gateway's idempotency keys make repeating a call safe.
 */
@Service
@RequiredArgsConstructor
public class PaymentSagaServiceImpl implements PaymentSagaService {

    private static final Logger log = LoggerFactory.getLogger(PaymentSagaServiceImpl.class);

    private final PaymentWriter paymentWriter;
    private final PaymentGateway gateway;

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @Observed(name = "payment.request", contextualName = "request payment")
    public void requestPayment(UUID eventId, Long orderId, Long customerId, BigDecimal amount, String currency) {
        Payment payment = paymentWriter.registerRequest(eventId, orderId, customerId, amount, currency);
        if (payment.getStatus() != PaymentStatus.PENDING) {
            log.info("Payment {} of order {} already has its intent ({})", payment.getId(), orderId,
                    payment.getStatus());
            return;
        }
        GatewayPayment intent = gateway.createIntent(PaymentIntentCommand.forOrder(orderId, amount, currency));
        Payment saved = paymentWriter.registerIntent(payment.getId(), gateway.provider(), intent);
        if (saved.getStatus() == PaymentStatus.CANCELLED) {
            // The order was cancelled while the intent was being created: it must not stay open at the gateway.
            log.info("Order {} was cancelled while creating its intent {}; cancelling it", orderId, intent.id());
            gateway.cancel(intent.id());
        }
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @Observed(name = "payment.cancel", contextualName = "cancel payment")
    public void cancelForOrder(UUID eventId, Long orderId) {
        CancellationPlan plan = paymentWriter.registerOrderCancellation(eventId, orderId);
        if (plan.payment().isEmpty()) {
            return;
        }
        Payment payment = plan.payment().get();
        switch (plan.action()) {
            case CANCEL -> {
                // If the customer paid in the meantime the payment is already SUCCEEDED: the late cancellation is
                // ignored and the charge is refunded.
                Payment updated = paymentWriter.applyResult(payment.getId(),
                        gateway.cancel(payment.getProviderPaymentId()));
                if (updated.needsRefund()) {
                    refund(updated);
                }
            }
            case REFUND -> refund(payment);
            case NONE -> log.debug("Payment {} of order {} needs nothing at the gateway", payment.getId(), orderId);
        }
    }

    private void refund(Payment payment) {
        gateway.refund(payment.getProviderPaymentId(), "refund-" + payment.getOrderId());
        paymentWriter.markRefunded(payment.getId());
    }
}
