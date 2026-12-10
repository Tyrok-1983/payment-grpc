package com.example.payment.inbox;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Запись durable inbox: принятая операция с ключом идемпотентности.
 * Таблица payment_inbox совмещает дедупликацию и очередь обработки.
 */
@Table("payment_inbox")
public record InboxEntry(
        @Id String requestId,
        String tenantId,
        String payload,
        String status,
        UUID resultPaymentId,
        int attempts,
        String lastError,
        Instant createdAt,
        Instant updatedAt) {
}
