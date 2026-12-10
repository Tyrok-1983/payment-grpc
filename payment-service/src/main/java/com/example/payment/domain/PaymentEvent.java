package com.example.payment.domain;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Событие жизненного цикла платежа (история для server streaming).
 */
@Table("payment_event")
public record PaymentEvent(
        @Id Long id,
        UUID paymentId,
        String eventType,
        Instant occurredAt,
        String payload) {
}
