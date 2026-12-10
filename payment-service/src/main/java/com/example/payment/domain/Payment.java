package com.example.payment.domain;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.PersistenceCreator;
import org.springframework.data.annotation.Transient;
import org.springframework.data.domain.Persistable;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Платёж в системе. Хранится в таблице payment; суммы - в минорных единицах.
 * Id назначается кодом, поэтому реализуем Persistable: без этого Spring Data JDBC
 * считает сущность с ненулевым id существующей и вместо INSERT выполняет UPDATE -
 * тот молча обновляет 0 строк, и платёж "теряется" без всякой ошибки.
 *
 * Поле isNew различает сущности, созданные кодом (INSERT при save()), от
 * загруженных из БД (UPDATE при save()).
 */
@Table("payment")
public record Payment(
        @Id UUID paymentId,
        String tenantId,
        String requestId,
        String currency,
        long amountMinor,
        String status,
        Instant createdAt,
        Instant updatedAt,
        @Transient boolean isNew) implements Persistable<UUID> {

    /** Spring вызывает этот конструктор при загрузке из БД: isNew = false. */
    @PersistenceCreator
    public Payment(UUID paymentId, String tenantId, String requestId,
                   String currency, long amountMinor, String status,
                   Instant createdAt, Instant updatedAt) {
        this(paymentId, tenantId, requestId, currency, amountMinor,
                status, createdAt, updatedAt, false);
    }

    /** Создаёт новую сущность для записи (INSERT при save()). */
    public static Payment newPayment(UUID paymentId, String tenantId, String requestId,
                                     String currency, long amountMinor, String status,
                                     Instant createdAt, Instant updatedAt) {
        return new Payment(paymentId, tenantId, requestId, currency, amountMinor,
                status, createdAt, updatedAt, true);
    }

    @Override
    public UUID getId() {
        return paymentId;
    }
    // isNew() генерируется сам компонентом isNew - это и есть контракт Persistable
}
