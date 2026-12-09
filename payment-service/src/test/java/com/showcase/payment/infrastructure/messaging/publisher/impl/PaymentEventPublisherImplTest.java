package com.showcase.payment.infrastructure.messaging.publisher.impl;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import com.showcase.common.infrastructure.messaging.outbox.OutboxEventWriter;
import com.showcase.events.payment.PaymentCompletedMessageDTO;
import com.showcase.events.payment.PaymentFailedMessageDTO;
import com.showcase.payment.domain.event.PaymentCompletedEvent;
import com.showcase.payment.domain.event.PaymentFailedEvent;
import com.showcase.payment.infrastructure.messaging.mapper.PaymentMessageMapperImpl;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentEventPublisherImplTest {

    private static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");

    @Mock
    private OutboxEventWriter outbox;

    private PaymentEventPublisherImpl publisher;

    @BeforeEach
    void setUp() {
        publisher = new PaymentEventPublisherImpl(outbox, new PaymentMessageMapperImpl());
    }

    @Nested
    @DisplayName("publish")
    class Publish {

        @Test
        @DisplayName("saves payment.completed in the outbox with the message's public contract")
        void publish_completed_shouldAppendToOutbox() {
            // when
            publisher.publish(new PaymentCompletedEvent(1L, 7L, NOW));

            // then
            verify(outbox).append(eq("Payment"), eq(1L), eq("payment.completed"),
                    eq(new PaymentCompletedMessageDTO(7L, 1L)), eq(NOW));
        }

        @Test
        @DisplayName("saves payment.failed in the outbox with the reason and the gateway's code")
        void publish_failed_shouldAppendToOutbox() {
            // when
            publisher.publish(new PaymentFailedEvent(1L, 7L, "PAYMENT_FAILED", "card_declined", NOW));

            // then
            verify(outbox).append(eq("Payment"), eq(1L), eq("payment.failed"),
                    eq(new PaymentFailedMessageDTO(7L, 1L, "PAYMENT_FAILED", "card_declined")), eq(NOW));
        }
    }
}
