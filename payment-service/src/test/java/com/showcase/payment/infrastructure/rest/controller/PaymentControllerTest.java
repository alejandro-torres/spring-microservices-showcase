package com.showcase.payment.infrastructure.rest.controller;

import static com.showcase.payment.testdata.PaymentMother.awaitingPaymentMethod;
import static com.showcase.payment.testdata.PaymentMother.payment;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.showcase.common.domain.exception.BusinessRuleException;
import com.showcase.common.domain.exception.ExternalServiceException;
import com.showcase.common.domain.exception.ResourceNotFoundException;
import com.showcase.common.domain.filter.FilterOperator;
import com.showcase.common.domain.page.PageResult;
import com.showcase.common.infrastructure.config.CommonWebAutoConfiguration;
import com.showcase.payment.application.service.PaymentService;
import com.showcase.payment.domain.exception.PaymentErrorCode;
import com.showcase.payment.domain.model.PaymentStatus;
import com.showcase.payment.infrastructure.rest.mapper.PaymentRestMapperImpl;
import com.showcase.payment.infrastructure.security.SecurityConfig;
import com.showcase.payment.testdata.TestJwt;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(PaymentController.class)
@Import({CommonWebAutoConfiguration.class, SecurityConfig.class, PaymentRestMapperImpl.class})
class PaymentControllerTest {

    private static final String VISA = """
            {"paymentMethodId":"pm_card_visa"}
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PaymentService paymentService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Nested
    @DisplayName("GET /payments")
    class FindAll {

        @Test
        @DisplayName("returns the page with the parsed filters")
        void findAll_withFilter_shouldReturnPage() throws Exception {
            given(paymentService.findAll(anyList(), any(), eq(false)))
                    .willReturn(new PageResult<>(List.of(awaitingPaymentMethod()), 0, 10, 1, 1, true, true));

            mockMvc.perform(get("/api/v1/payments").param("filter", "status:in:FAILED,SUCCEEDED")
                            .with(TestJwt.reader()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].status").value("REQUIRES_PAYMENT_METHOD"))
                    .andExpect(jsonPath("$.totalElements").value(1));

            verify(paymentService).findAll(argThat(filters -> filters.size() == 1
                    && filters.getFirst().field().equals("status")
                    && filters.getFirst().operator() == FilterOperator.IN), any(), eq(false));
        }

        @Test
        @DisplayName("rejects a field that is not in the whitelist with 400")
        void findAll_unknownField_shouldReturn400() throws Exception {
            mockMvc.perform(get("/api/v1/payments").param("filter", "providerPaymentId:eq:pi_1")
                            .with(TestJwt.reader()))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("only an ADMIN sees the inactive ones")
        void findAll_includeInactiveWithoutAdmin_shouldReturn403() throws Exception {
            mockMvc.perform(get("/api/v1/payments").param("includeInactive", "true").with(TestJwt.customer()))
                    .andExpect(status().isForbidden());

            verify(paymentService, never()).findAll(anyList(), any(), anyBoolean());
        }

        @Test
        @DisplayName("without a token responds 401")
        void findAll_withoutToken_shouldReturn401() throws Exception {
            mockMvc.perform(get("/api/v1/payments")).andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("GET /payments/{id} and /payments/orders/{orderId}")
    class FindOne {

        @Test
        @DisplayName("returns the payment without the client secret")
        void findById_shouldReturnPayment() throws Exception {
            given(paymentService.findById(1L)).willReturn(awaitingPaymentMethod());

            mockMvc.perform(get("/api/v1/payments/1").with(TestJwt.reader()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.orderId").value(7))
                    .andExpect(jsonPath("$.amount").value(30.00))
                    .andExpect(jsonPath("$.currency").value("EUR"))
                    .andExpect(jsonPath("$.providerPaymentId").value("pi_test_1"))
                    .andExpect(jsonPath("$.clientSecret").doesNotExist());
        }

        @Test
        @DisplayName("returns 404 in the common format, in Spanish when asked")
        void findByOrderId_unknown_shouldReturn404() throws Exception {
            given(paymentService.findByOrderId(7L))
                    .willThrow(new ResourceNotFoundException(PaymentErrorCode.ORDER_PAYMENT_NOT_FOUND, 7L));

            mockMvc.perform(get("/api/v1/payments/orders/7").with(TestJwt.reader())
                            .header(HttpHeaders.ACCEPT_LANGUAGE, "es"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ORDER_PAYMENT_NOT_FOUND"))
                    .andExpect(jsonPath("$.message").value(
                            "El pedido 7 no tiene ningún pago (se crea cuando se reserva su stock)."));
        }
    }

    @Nested
    @DisplayName("POST /payments/orders/{orderId}/confirm")
    class Confirm {

        @Test
        @DisplayName("returns 200 with the charged payment")
        void confirm_visa_shouldReturn200() throws Exception {
            given(paymentService.confirm(7L, "pm_card_visa")).willReturn(payment(PaymentStatus.SUCCEEDED));

            mockMvc.perform(post("/api/v1/payments/orders/7/confirm").with(TestJwt.customer())
                            .contentType(MediaType.APPLICATION_JSON).content(VISA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        }

        @Test
        @DisplayName("a declined card is also 200, with the payment FAILED and the gateway's code")
        void confirm_declined_shouldReturn200Failed() throws Exception {
            given(paymentService.confirm(7L, "pm_card_chargeDeclined")).willReturn(payment(PaymentStatus.FAILED));

            mockMvc.perform(post("/api/v1/payments/orders/7/confirm").with(TestJwt.customer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"paymentMethodId\":\"pm_card_chargeDeclined\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("FAILED"))
                    .andExpect(jsonPath("$.failureCode").value("card_declined"));
        }

        @Test
        @DisplayName("rejects something that is not a payment method id, such as a card number, with 400")
        void confirm_cardNumber_shouldReturn400() throws Exception {
            mockMvc.perform(post("/api/v1/payments/orders/7/confirm").with(TestJwt.customer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"paymentMethodId\":\"4242424242424242\"}"))
                    .andExpect(status().isBadRequest());

            verify(paymentService, never()).confirm(any(), anyString());
        }

        @Test
        @DisplayName("returns 422 when the payment cannot be confirmed")
        void confirm_notConfirmable_shouldReturn422() throws Exception {
            given(paymentService.confirm(7L, "pm_card_visa")).willThrow(new BusinessRuleException(
                    PaymentErrorCode.PAYMENT_NOT_CONFIRMABLE, 1L, PaymentStatus.SUCCEEDED));

            mockMvc.perform(post("/api/v1/payments/orders/7/confirm").with(TestJwt.customer())
                            .contentType(MediaType.APPLICATION_JSON).content(VISA))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("PAYMENT_NOT_CONFIRMABLE"));
        }

        @Test
        @DisplayName("returns 503 when the gateway is down")
        void confirm_gatewayDown_shouldReturn503() throws Exception {
            given(paymentService.confirm(7L, "pm_card_visa"))
                    .willThrow(new ExternalServiceException(PaymentErrorCode.PAYMENT_GATEWAY_UNAVAILABLE));

            mockMvc.perform(post("/api/v1/payments/orders/7/confirm").with(TestJwt.customer())
                            .contentType(MediaType.APPLICATION_JSON).content(VISA))
                    .andExpect(status().isServiceUnavailable());
        }

        @Test
        @DisplayName("a user who can only read gets 403")
        void confirm_reader_shouldReturn403() throws Exception {
            mockMvc.perform(post("/api/v1/payments/orders/7/confirm").with(TestJwt.reader())
                            .contentType(MediaType.APPLICATION_JSON).content(VISA))
                    .andExpect(status().isForbidden());
        }
    }
}
