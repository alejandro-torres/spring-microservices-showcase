package com.showcase.payment.infrastructure.client.impl;

import com.showcase.common.domain.exception.InvalidRequestException;
import com.showcase.payment.application.client.GatewayPayment;
import com.showcase.payment.application.client.PaymentGateway;
import com.showcase.payment.application.client.PaymentIntentCommand;
import com.showcase.payment.domain.exception.PaymentErrorCode;
import com.showcase.payment.domain.model.PaymentStatus;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Gateway without a gateway: the default, so the build, the tests, Compose and Kubernetes work without a Stripe
 * account or Internet access. It accepts the same test payment methods as Stripe and answers like it.
 * <p>
 * It keeps no state, so it works the same with several replicas and after a restart: the intent's id comes from
 * the idempotency key (the same order always gets the same intent) and the result only depends on the payment
 * method. The price is that it cannot know whether an intent was already charged when it is cancelled; the
 * services' tests cover that race with a mocked gateway.
 */
@Component
@ConditionalOnProperty(name = "showcase.payment.provider", havingValue = "fake", matchIfMissing = true)
public class FakePaymentGatewayImpl implements PaymentGateway {

    static final String PROVIDER = "fake";
    private static final Logger log = LoggerFactory.getLogger(FakePaymentGatewayImpl.class);

    /** Stripe's test payment methods and what they do (https://docs.stripe.com/testing). */
    static final Map<String, Outcome> TEST_PAYMENT_METHODS = Map.of(
            "pm_card_visa", new Outcome(PaymentStatus.SUCCEEDED, null),
            "pm_card_mastercard", new Outcome(PaymentStatus.SUCCEEDED, null),
            "pm_card_chargeDeclined", new Outcome(PaymentStatus.FAILED, "card_declined"),
            "pm_card_chargeDeclinedInsufficientFunds", new Outcome(PaymentStatus.FAILED, "insufficient_funds"),
            "pm_card_chargeDeclinedExpiredCard", new Outcome(PaymentStatus.FAILED, "expired_card"),
            "pm_card_threeDSecure2Required", new Outcome(PaymentStatus.REQUIRES_ACTION, null));

    @Override
    public String provider() {
        return PROVIDER;
    }

    @Override
    public GatewayPayment createIntent(PaymentIntentCommand command) {
        String id = "pi_fake_" + UUID.nameUUIDFromBytes(command.idempotencyKey().getBytes(StandardCharsets.UTF_8))
                .toString().replace("-", "");
        log.info("Fake gateway: intent {} for order {} ({} {})", id, command.orderId(), command.amount(),
                command.currency());
        return new GatewayPayment(id, PaymentStatus.REQUIRES_PAYMENT_METHOD, null);
    }

    @Override
    public GatewayPayment confirm(String providerPaymentId, String paymentMethodId) {
        Outcome outcome = TEST_PAYMENT_METHODS.get(paymentMethodId);
        if (outcome == null) {
            throw new InvalidRequestException(PaymentErrorCode.INVALID_PAYMENT_METHOD, paymentMethodId);
        }
        log.info("Fake gateway: intent {} confirmed with {} → {}", providerPaymentId, paymentMethodId,
                outcome.status());
        return new GatewayPayment(providerPaymentId, outcome.status(), outcome.failureCode());
    }

    @Override
    public GatewayPayment cancel(String providerPaymentId) {
        log.info("Fake gateway: intent {} cancelled", providerPaymentId);
        return new GatewayPayment(providerPaymentId, PaymentStatus.CANCELLED, null);
    }

    @Override
    public void refund(String providerPaymentId, String idempotencyKey) {
        log.info("Fake gateway: intent {} refunded ({})", providerPaymentId, idempotencyKey);
    }

    record Outcome(PaymentStatus status, String failureCode) {
    }
}
