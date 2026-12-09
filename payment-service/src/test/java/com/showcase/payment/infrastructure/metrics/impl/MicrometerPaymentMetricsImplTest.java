package com.showcase.payment.infrastructure.metrics.impl;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class MicrometerPaymentMetricsImplTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final MicrometerPaymentMetricsImpl metrics = new MicrometerPaymentMetricsImpl(registry);

    private double count(String event, String reason) {
        return registry.get("showcase.payments").tag("event", event).tag("reason", reason).counter().count();
    }

    @Nested
    @DisplayName("payment counters")
    class Counters {

        @Test
        @DisplayName("counts each lifecycle event separately")
        void events_shouldBeCountedSeparately() {
            // when
            metrics.paymentRequested();
            metrics.paymentRequested();
            metrics.paymentSucceeded();
            metrics.paymentCancelled();
            metrics.paymentRefunded();

            // then
            assertThat(count("requested", "none")).isEqualTo(2);
            assertThat(count("succeeded", "none")).isEqualTo(1);
            assertThat(count("cancelled", "none")).isEqualTo(1);
            assertThat(count("refunded", "none")).isEqualTo(1);
        }

        @Test
        @DisplayName("failed ones carry the gateway's code as a tag")
        void failed_shouldBeTaggedWithReason() {
            // when
            metrics.paymentFailed("card_declined");
            metrics.paymentFailed(null);

            // then
            assertThat(count("failed", "card_declined")).isEqualTo(1);
            assertThat(count("failed", "unknown")).isEqualTo(1);
        }
    }
}
