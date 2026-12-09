package com.showcase.payment.infrastructure.metrics.impl;

import com.showcase.common.infrastructure.metrics.AfterCommit;
import com.showcase.payment.application.metrics.PaymentMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * {@code showcase.payments} counter with the {@code event} tag (requested, succeeded, failed, cancelled,
 * refunded) and, for failed ones, {@code reason} (the gateway's code). It is incremented after the commit: a
 * payment whose transaction fails does not count.
 */
@Component
@RequiredArgsConstructor
public class MicrometerPaymentMetricsImpl implements PaymentMetrics {

    static final String NAME = "showcase.payments";

    private final MeterRegistry registry;

    @Override
    public void paymentRequested() {
        increment("requested", "none");
    }

    @Override
    public void paymentSucceeded() {
        increment("succeeded", "none");
    }

    @Override
    public void paymentFailed(String detail) {
        increment("failed", detail == null ? "unknown" : detail);
    }

    @Override
    public void paymentCancelled() {
        increment("cancelled", "none");
    }

    @Override
    public void paymentRefunded() {
        increment("refunded", "none");
    }

    private void increment(String event, String reason) {
        Counter counter = Counter.builder(NAME)
                .description("Payments by lifecycle event")
                .tag("event", event)
                .tag("reason", reason)
                .register(registry);
        AfterCommit.run(counter::increment);
    }
}
