package com.showcase.payment.infrastructure.persistence.mapper;

import com.showcase.payment.domain.model.Payment;
import com.showcase.payment.infrastructure.persistence.entity.PaymentEntity;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

@Mapper(componentModel = "spring")
public interface PaymentEntityMapper {

    Payment toDomain(PaymentEntity entity);

    @Mapping(target = "id", ignore = true)
    void copyToEntity(Payment payment, @MappingTarget PaymentEntity entity);
}
