package com.showcase.payment.infrastructure.rest.controller;

import static com.showcase.common.domain.filter.FilterOperator.BETWEEN;
import static com.showcase.common.domain.filter.FilterOperator.EQ;
import static com.showcase.common.domain.filter.FilterOperator.GTE;
import static com.showcase.common.domain.filter.FilterOperator.IN;
import static com.showcase.common.domain.filter.FilterOperator.LTE;

import com.showcase.common.infrastructure.rest.dto.response.PageResponseDTO;
import com.showcase.common.infrastructure.rest.filter.FilterCriteriaParser;
import com.showcase.common.infrastructure.rest.filter.FilterFields;
import com.showcase.common.infrastructure.rest.filter.FilterParameters;
import com.showcase.common.infrastructure.rest.filter.FilterableField;
import com.showcase.common.infrastructure.rest.page.PageQueryParser;
import com.showcase.payment.application.service.PaymentService;
import com.showcase.payment.domain.model.PaymentStatus;
import com.showcase.payment.infrastructure.rest.dto.request.ConfirmPaymentRequestDTO;
import com.showcase.payment.infrastructure.rest.dto.response.PaymentResponseDTO;
import com.showcase.payment.infrastructure.rest.mapper.PaymentRestMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Payments are created by the saga (when the order's stock is reserved), not by the API: here they are queried
 * and confirmed.
 */
@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
public class PaymentController {

    static final FilterFields FILTERS = FilterFields.of(
            FilterableField.of("status", PaymentStatus.class, EQ, IN),
            FilterableField.of("orderId", Long.class, EQ),
            FilterableField.of("customerId", Long.class, EQ),
            FilterableField.of("currency", String.class, EQ),
            FilterableField.of("amount", BigDecimal.class, GTE, LTE, BETWEEN),
            FilterableField.of("createdAt", Instant.class, GTE, LTE, BETWEEN));

    static final Set<String> SORT = Set.of("id", "amount", "status", "createdAt");

    private final PaymentService paymentService;
    private final PaymentRestMapper mapper;
    private final FilterCriteriaParser filterParser;

    /** E.g. {@code ?filter=status:in:FAILED,CANCELLED&filter=amount:gte:100&sort=createdAt&direction=desc}. */
    @PreAuthorize("hasAuthority('payment:read') and (!#includeInactive or hasRole('ADMIN'))")
    @GetMapping
    public PageResponseDTO<PaymentResponseDTO> findAll(
            FilterParameters filter,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "id") String sort,
            @RequestParam(defaultValue = "ASC") String direction,
            @RequestParam(defaultValue = "false") boolean includeInactive) {
        return PageResponseDTO.from(paymentService.findAll(filterParser.parse(filter.values(), FILTERS),
                PageQueryParser.parse(page, size, sort, direction, SORT), includeInactive), mapper::toResponse);
    }

    @PreAuthorize("hasAuthority('payment:read')")
    @GetMapping("/{id}")
    public PaymentResponseDTO findById(@PathVariable @Positive Long id) {
        return mapper.toResponse(paymentService.findById(id));
    }

    /** The payment of an order (it exists once the order's stock is reserved). */
    @PreAuthorize("hasAuthority('payment:read')")
    @GetMapping("/orders/{orderId}")
    public PaymentResponseDTO findByOrderId(@PathVariable @Positive Long orderId) {
        return mapper.toResponse(paymentService.findByOrderId(orderId));
    }

    /**
     * Pays the order. 200 with the payment's new status, also when the card is declined (FAILED): the request
     * was right, the charge was not.
     */
    @PreAuthorize("hasAuthority('payment:write')")
    @PostMapping("/orders/{orderId}/confirm")
    public PaymentResponseDTO confirm(@PathVariable @Positive Long orderId,
                                      @Valid @RequestBody ConfirmPaymentRequestDTO request) {
        return mapper.toResponse(paymentService.confirm(orderId, request.paymentMethodId()));
    }
}
