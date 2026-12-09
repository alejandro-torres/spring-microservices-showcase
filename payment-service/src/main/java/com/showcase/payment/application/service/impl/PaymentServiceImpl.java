package com.showcase.payment.application.service.impl;

import com.showcase.common.domain.exception.ResourceNotFoundException;
import com.showcase.common.domain.filter.FilterCriterion;
import com.showcase.common.domain.page.PageQuery;
import com.showcase.common.domain.page.PageResult;
import com.showcase.payment.application.client.GatewayPayment;
import com.showcase.payment.application.client.PaymentGateway;
import com.showcase.payment.application.service.PaymentService;
import com.showcase.payment.application.service.PaymentWriter;
import com.showcase.payment.domain.exception.PaymentErrorCode;
import com.showcase.payment.domain.model.Payment;
import com.showcase.payment.domain.repository.PaymentRepository;
import io.micrometer.observation.annotation.Observed;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class PaymentServiceImpl implements PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentServiceImpl.class);

    private final PaymentRepository paymentRepository;
    private final PaymentWriter paymentWriter;
    private final PaymentGateway gateway;

    @Override
    public Payment findById(Long id) {
        return paymentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(PaymentErrorCode.PAYMENT_NOT_FOUND, id));
    }

    @Override
    public Payment findByOrderId(Long orderId) {
        return paymentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(PaymentErrorCode.ORDER_PAYMENT_NOT_FOUND, orderId));
    }

    @Override
    public PageResult<Payment> findAll(List<FilterCriterion> filters, PageQuery pageQuery, boolean includeInactive) {
        return paymentRepository.findAll(filters, pageQuery, includeInactive);
    }

    /**
     * Read, call the gateway without a transaction and save its answer. Two confirmations at once both reach
     * the gateway, which charges the intent only once; the second save gets the same status and changes nothing.
     * <p>
     * If the order is cancelled while the customer pays, the cancellation (order-service's event) finds the
     * intent charged at the gateway and refunds it: this method does not need to.
     */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @Observed(name = "payment.confirm", contextualName = "confirm payment")
    public Payment confirm(Long orderId, String paymentMethodId) {
        Payment payment = findByOrderId(orderId);
        payment.checkConfirmable();
        GatewayPayment result = gateway.confirm(payment.getProviderPaymentId(), paymentMethodId);
        try {
            return paymentWriter.applyResult(payment.getId(), result);
        } catch (RuntimeException e) {
            // The gateway has already answered (perhaps charged): the gap must be visible until it is reconciled.
            log.error("Payment {} of order {}: the gateway answered {} for {} but it could not be stored",
                    payment.getId(), orderId, result.status(), payment.getProviderPaymentId(), e);
            throw e;
        }
    }
}
