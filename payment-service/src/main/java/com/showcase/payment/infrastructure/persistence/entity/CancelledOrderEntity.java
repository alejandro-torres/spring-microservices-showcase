package com.showcase.payment.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Technical record (like {@code processed_event}): no soft delete or version, it is only inserted. */
@Entity
@Table(name = "cancelled_orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class CancelledOrderEntity {

    @Id
    @Column(name = "order_id")
    private Long orderId;

    @Column(name = "cancelled_at", nullable = false)
    private Instant cancelledAt;
}
