package com.showcase.payment.infrastructure.persistence.repository;

import com.showcase.payment.infrastructure.persistence.entity.CancelledOrderEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CancelledOrderJpaRepository extends JpaRepository<CancelledOrderEntity, Long> {
}
