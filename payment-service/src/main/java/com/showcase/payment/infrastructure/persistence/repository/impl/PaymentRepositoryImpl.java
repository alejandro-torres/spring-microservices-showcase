package com.showcase.payment.infrastructure.persistence.repository.impl;

import com.showcase.common.domain.exception.ResourceNotFoundException;
import com.showcase.common.domain.filter.FilterCriterion;
import com.showcase.common.domain.page.PageQuery;
import com.showcase.common.domain.page.PageResult;
import com.showcase.common.infrastructure.persistence.page.SpringDataPageAdapter;
import com.showcase.common.infrastructure.persistence.specification.FilterMapping;
import com.showcase.common.infrastructure.persistence.specification.GenericSpecificationBuilder;
import com.showcase.payment.domain.exception.PaymentErrorCode;
import com.showcase.payment.domain.model.Payment;
import com.showcase.payment.domain.repository.PaymentRepository;
import com.showcase.payment.infrastructure.persistence.entity.PaymentEntity;
import com.showcase.payment.infrastructure.persistence.mapper.PaymentEntityMapper;
import com.showcase.payment.infrastructure.persistence.repository.PaymentJpaRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PaymentRepositoryImpl implements PaymentRepository {

    static final FilterMapping MAPPING = FilterMapping.of(Map.of());

    private final PaymentJpaRepository jpaRepository;
    private final PaymentEntityMapper mapper;
    private final GenericSpecificationBuilder specificationBuilder;

    /**
     * {@code @Version}: if another transaction (another replica, or the confirmation racing with a cancellation)
     * changed the payment after this one loaded it, the UPDATE fails with an optimistic locking conflict instead
     * of overwriting it, and the request or message is retried.
     */
    @Override
    public Payment save(Payment payment) {
        PaymentEntity entity = payment.getId() == null ? new PaymentEntity() : jpaRepository.findById(payment.getId())
                .orElseThrow(() -> new ResourceNotFoundException(PaymentErrorCode.PAYMENT_NOT_FOUND, payment.getId()));
        mapper.copyToEntity(payment, entity);
        return mapper.toDomain(jpaRepository.saveAndFlush(entity));
    }

    @Override
    public Optional<Payment> findById(Long id) {
        return jpaRepository.findByIdAndActiveTrue(id).map(mapper::toDomain);
    }

    @Override
    public Optional<Payment> findByOrderId(Long orderId) {
        return jpaRepository.findByOrderIdAndActiveTrue(orderId).map(mapper::toDomain);
    }

    @Override
    public PageResult<Payment> findAll(List<FilterCriterion> filters, PageQuery pageQuery, boolean includeInactive) {
        Page<PaymentEntity> page = jpaRepository.findAll(specificationBuilder.build(filters, MAPPING, includeInactive),
                SpringDataPageAdapter.toPageable(pageQuery, MAPPING));
        return SpringDataPageAdapter.toPageResult(page, mapper::toDomain);
    }
}
