package com.showcase.payment.domain.repository;

import com.showcase.common.domain.filter.FilterCriterion;
import com.showcase.common.domain.page.PageQuery;
import com.showcase.common.domain.page.PageResult;
import com.showcase.payment.domain.model.Payment;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository {

    Payment save(Payment payment);

    /** Active payments only. */
    Optional<Payment> findById(Long id);

    /** An order has at most one payment. */
    Optional<Payment> findByOrderId(Long orderId);

    PageResult<Payment> findAll(List<FilterCriterion> filters, PageQuery pageQuery, boolean includeInactive);
}
