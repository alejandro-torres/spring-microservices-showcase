package com.showcase.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

/**
 * End to end against the full system (docker compose), everything through the gateway:
 * <pre>
 * docker compose up -d --build
 * ./mvnw -Pe2e -pl e2e-tests verify
 * </pre>
 * The gateway URL is changed with {@code -De2e.base-url=...}. It uses the {@code admin} user from the sample
 * data of the {@code dev} profile.
 */
class ShowcaseE2EIT {

    static final String BASE_URL = System.getProperty("e2e.base-url", "http://localhost:8080");
    static final Duration SAGA_TIMEOUT = Duration.ofSeconds(60);

    private static ShowcaseClient admin;

    @BeforeAll
    static void login() throws Exception {
        admin = new ShowcaseClient(BASE_URL);
        admin.login("admin", System.getProperty("e2e.admin-password", "Showcase-Dev-2026!"));
    }

    @Nested
    @DisplayName("order from end to end")
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    class OrderFlow {

        @Test
        @Order(1)
        @DisplayName("auth-service token → product → customer → order with its stock reserved → payment that confirms "
                + "it → cancellation that refunds the payment and returns the stock")
        void fullOrderSaga() throws Exception {
            // given: a product with 3 units and a customer with an address
            long productId = createProduct(3);
            long customerId = createCustomer();

            // when: an order of 2 units is created
            var order = admin.post("/api/v1/orders", """
                    {"customerId":%d,"items":[{"productId":%d,"quantity":2}]}""".formatted(customerId, productId));

            // then: it starts PENDING, with a trace, and the saga reserves the stock and waits for the payment
            assertThat(order.status()).isEqualTo(201);
            assertThat(order.body().get("status").asString()).isEqualTo("PENDING");
            assertThat(order.traceId()).isNotBlank();
            long orderId = order.body().get("id").asLong();
            awaitOrderStatus(orderId, "AWAITING_PAYMENT");
            assertThat(stockOf(productId)).isEqualTo(1);
            awaitPaymentStatus(orderId, "REQUIRES_PAYMENT_METHOD");

            // when: the customer pays with a test card
            var payment = pay(orderId, "pm_card_visa");

            // then: the payment succeeds and the saga confirms the order
            assertThat(payment.status()).isEqualTo(200);
            assertThat(payment.body().get("status").asString()).isEqualTo("SUCCEEDED");
            assertThat(payment.body().get("amount").decimalValue()).isEqualByComparingTo("39.80");
            awaitOrderStatus(orderId, "CONFIRMED");

            // when: it is cancelled
            var cancelled = admin.put("/api/v1/orders/" + orderId + "/cancel", null);

            // then: the compensation refunds the payment and returns the 2 units
            assertThat(cancelled.status()).isEqualTo(200);
            assertThat(cancelled.body().get("status").asString()).isEqualTo("CANCELLED");
            awaitPaymentStatus(orderId, "REFUNDED");
            await().atMost(SAGA_TIMEOUT).pollInterval(Duration.ofSeconds(1)).untilAsserted(() ->
                    assertThat(stockOf(productId)).isEqualTo(3));
        }

        @Test
        @Order(3)
        @DisplayName("a declined card rejects the order and returns its stock")
        void declinedCard_shouldRejectOrderAndReturnStock() throws Exception {
            // given: an order waiting for its payment
            long productId = createProduct(3);
            long orderId = admin.post("/api/v1/orders", """
                    {"customerId":%d,"items":[{"productId":%d,"quantity":2}]}""".formatted(createCustomer(), productId))
                    .body().get("id").asLong();
            awaitOrderStatus(orderId, "AWAITING_PAYMENT");
            awaitPaymentStatus(orderId, "REQUIRES_PAYMENT_METHOD");

            // when: the card is declined
            var payment = pay(orderId, "pm_card_chargeDeclined");

            // then: the payment fails with the card's code, the order is rejected and the stock comes back
            assertThat(payment.status()).isEqualTo(200);
            assertThat(payment.body().get("status").asString()).isEqualTo("FAILED");
            assertThat(payment.body().get("failureCode").asString()).isEqualTo("card_declined");
            awaitOrderStatus(orderId, "REJECTED");
            assertThat(admin.get("/api/v1/orders/" + orderId).body().get("rejectionReason").asString())
                    .isEqualTo("PAYMENT_FAILED");
            await().atMost(SAGA_TIMEOUT).pollInterval(Duration.ofSeconds(1)).untilAsserted(() ->
                    assertThat(stockOf(productId)).isEqualTo(3));
        }

        @Test
        @Order(2)
        @DisplayName("an order requesting more stock than available is rejected before creating it (422 INSUFFICIENT_STOCK)")
        void orderWithoutStock_shouldBeRejected() throws Exception {
            long productId = createProduct(1);
            long customerId = createCustomer();

            var order = admin.post("/api/v1/orders", """
                    {"customerId":%d,"items":[{"productId":%d,"quantity":5}]}""".formatted(customerId, productId));

            assertThat(order.status()).isEqualTo(422);
            assertThat(order.body().get("code").asString()).isEqualTo("INSUFFICIENT_STOCK");
            assertThat(order.body().get("traceId").asString()).isEqualTo(order.traceId());
        }
    }

    /** A product priced 19.90 with {@code stock} units, in a category of its own. */
    private static long createProduct(int stock) throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        var category = admin.post("/api/v1/categories", """
                {"name":"E2E %s"}""".formatted(suffix));
        assertThat(category.status()).isEqualTo(201);
        var product = admin.post("/api/v1/products", """
                {"name":"Product E2E %s","price":19.90,"stock":%d,"categoryId":%d}"""
                .formatted(suffix, stock, category.body().get("id").asLong()));
        assertThat(product.status()).isEqualTo(201);
        return product.body().get("id").asLong();
    }

    private static long createCustomer() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        var customer = admin.post("/api/v1/customers", """
                {"firstName":"Customer","lastName":"E2E","email":"e2e.%s@example.com",
                 "addresses":[{"street":"Main Street 1","city":"Madrid","postalCode":"28013","country":"ES"}]}"""
                .formatted(suffix));
        assertThat(customer.status()).isEqualTo(201);
        return customer.body().get("id").asLong();
    }

    private static ShowcaseClient.Response pay(long orderId, String paymentMethodId) throws Exception {
        return admin.post("/api/v1/payments/orders/" + orderId + "/confirm", """
                {"paymentMethodId":"%s"}""".formatted(paymentMethodId));
    }

    private static int stockOf(long productId) throws Exception {
        return admin.get("/api/v1/products/" + productId).body().get("stock").asInt();
    }

    private static void awaitOrderStatus(long orderId, String status) {
        await().atMost(SAGA_TIMEOUT).pollInterval(Duration.ofSeconds(1)).untilAsserted(() ->
                assertThat(admin.get("/api/v1/orders/" + orderId).body().get("status").asString())
                        .isEqualTo(status));
    }

    /** payment-service creates the payment when it receives order.payment-requested: until then it answers 404. */
    private static void awaitPaymentStatus(long orderId, String status) {
        await().atMost(SAGA_TIMEOUT).pollInterval(Duration.ofSeconds(1)).untilAsserted(() -> {
            var payment = admin.get("/api/v1/payments/orders/" + orderId);
            assertThat(payment.status()).isEqualTo(200);
            assertThat(payment.body().get("status").asString()).isEqualTo(status);
        });
    }

    @Nested
    @DisplayName("gateway security")
    class GatewaySecurity {

        @Test
        @DisplayName("without a token the API responds 401 in the common format")
        void withoutToken_shouldReturn401() throws Exception {
            var response = new ShowcaseClient(BASE_URL).get("/api/v1/orders");

            assertThat(response.status()).isEqualTo(401);
            assertThat(response.body().get("code").asString()).isEqualTo("UNAUTHORIZED");
        }
    }
}
