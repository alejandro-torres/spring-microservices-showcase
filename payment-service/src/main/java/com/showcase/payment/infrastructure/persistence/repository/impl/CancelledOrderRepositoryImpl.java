package com.showcase.payment.infrastructure.persistence.repository.impl;

import com.showcase.payment.domain.repository.CancelledOrderRepository;
import com.showcase.payment.infrastructure.persistence.entity.CancelledOrderEntity;
import com.showcase.payment.infrastructure.persistence.repository.CancelledOrderJpaRepository;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class CancelledOrderRepositoryImpl implements CancelledOrderRepository {

    private final CancelledOrderJpaRepository jpaRepository;

    @Override
    public void register(Long orderId, Instant cancelledAt) {
        if (!jpaRepository.existsById(orderId)) {
            jpaRepository.saveAndFlush(new CancelledOrderEntity(orderId, cancelledAt));
        }
    }

    @Override
    public boolean isCancelled(Long orderId) {
        return jpaRepository.existsById(orderId);
    }
}
