package com.showcase.payment.infrastructure.rest.mapper;

import com.showcase.payment.domain.model.Payment;
import com.showcase.payment.infrastructure.rest.dto.response.PaymentResponseDTO;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface PaymentRestMapper {

    PaymentResponseDTO toResponse(Payment payment);
}
