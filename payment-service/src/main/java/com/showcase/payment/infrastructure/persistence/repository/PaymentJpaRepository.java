package com.showcase.payment.infrastructure.persistence.repository;

import com.showcase.payment.infrastructure.persistence.entity.PaymentEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface PaymentJpaRepository extends JpaRepository<PaymentEntity, Long>,
        JpaSpecificationExecutor<PaymentEntity> {

    Optional<PaymentEntity> findByIdAndActiveTrue(Long id);

    Optional<PaymentEntity> findByOrderIdAndActiveTrue(Long orderId);
}
