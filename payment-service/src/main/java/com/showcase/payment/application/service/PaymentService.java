package com.showcase.payment.application.service;

import com.showcase.common.domain.filter.FilterCriterion;
import com.showcase.common.domain.page.PageQuery;
import com.showcase.common.domain.page.PageResult;
import com.showcase.payment.domain.model.Payment;
import java.util.List;

/** Payment use cases of the REST API (inbound port). */
public interface PaymentService {

    Payment findById(Long id);

    Payment findByOrderId(Long orderId);

    PageResult<Payment> findAll(List<FilterCriterion> filters, PageQuery pageQuery, boolean includeInactive);

    /**
     * Pays the order with a payment method, as the customer would do from a browser with Stripe.js. A declined
     * card does not fail the call: the payment comes back FAILED and the order is rejected.
     */
    Payment confirm(Long orderId, String paymentMethodId);
}
