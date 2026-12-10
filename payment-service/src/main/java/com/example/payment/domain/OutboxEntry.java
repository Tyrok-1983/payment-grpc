package com.example.payment.domain;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Запись outbox: событие, которое публикуется в Kafka атомарно с операцией БД.
 */
@Table("payment_outbox")
public record OutboxEntry(
        @Id Long id,
        UUID paymentId,
        String eventType,
        String payload,
        boolean published,
        Instant createdAt) {
}
