package com.example.payment.inbox;

import com.example.payment.api.errors.BusinessException;
import com.example.payment.api.errors.ErrorReason;
import com.example.payment.config.PaymentProps;
import com.example.payment.metrics.PaymentMetrics;
import com.example.payment.v1.CreatePaymentRequest;
import com.google.protobuf.util.JsonFormat;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Приём операций в durable inbox. Один механизм решает load leveling и
 * load shedding (лимиты из properties), идемпотентность обеспечивает
 * атомарный INSERT ... ON CONFLICT DO NOTHING: ретрай с тем же ключом
 * возвращает сохранённый результат, второй платёж не создаётся.
 * Гонка между потоками/репликами дополнительно страхуется перехватом
 * DataIntegrityViolationException: обе ветки ведут в одну дедупликацию.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InboxService {

    /** Состояние приёма: операция встала в очередь. */
    public static final String STATE_ACCEPTED = "ACCEPTED";

    /** Состояние приёма: ретрай ключа, результат уже готов. */
    public static final String STATE_DONE = "DONE";

    /** Результат приёма: состояние ACCEPTED (в очереди) или DONE (повтор ключа). */
    public record AcceptResult(String requestId, String state, UUID paymentId) {}

    private final InboxRepository inboxRepo;
    private final JdbcTemplate jdbc;
    private final MeterRegistry metrics;
    private final PaymentProps props;

    /**
     * Принимает операцию в inbox с проверкой лимитов и дедупликацией.
     *
     * @param tenantId       тенант
     * @param idempotencyKey ключ идемпотентности из metadata
     * @param request        протокольный запрос
     * @return результат приёма: ACCEPTED или DONE с идентификатором платежа
     */
    @Transactional
    public AcceptResult accept(String tenantId, String idempotencyKey, CreatePaymentRequest request) {
        if (StringUtils.isBlank(idempotencyKey)) {
            throw BusinessException.of(ErrorReason.IDEMPOTENCY_KEY_REQUIRED,
                    "metadata x-idempotency-key is required");
        }
        if (inboxRepo.countByStatus(InboxStatus.PENDING) >= props.inbox().maxDepth()) {
            metrics.counter(PaymentMetrics.INBOX_REJECTED, PaymentMetrics.TAG_REASON,
                    PaymentMetrics.REASON_INBOX_OVERFLOW).increment();
            throw BusinessException.of(ErrorReason.INBOX_OVERFLOW, "inbox queue is full",
                    Map.of("max_depth", String.valueOf(props.inbox().maxDepth())));
        }
        if (inboxRepo.countByTenantIdAndStatus(tenantId, InboxStatus.PENDING) >= props.inbox().perTenantCap()) {
            metrics.counter(PaymentMetrics.INBOX_REJECTED, PaymentMetrics.TAG_REASON,
                    PaymentMetrics.REASON_TENANT_CAP).increment();
            throw BusinessException.of(ErrorReason.TENANT_CAP_EXCEEDED, "tenant pending cap exceeded",
                    Map.of("cap", String.valueOf(props.inbox().perTenantCap())));
        }
        if (!props.supportsCurrency(request.getCurrency())) {
            throw BusinessException.of(ErrorReason.CURRENCY_NOT_SUPPORTED,
                    "currency %s is not supported".formatted(request.getCurrency()),
                    Map.of("currency", request.getCurrency()));
        }

        // Драйвер PostgreSQL не умеет мапить Instant через setObject без явного
        // SQL-типа (PSQLException: Can't infer the SQL type), поэтому пишем в
        // базу через java.sql.Timestamp — он гарантированно приводится к timestamptz.
        Timestamp now = Timestamp.from(Instant.now());
        int inserted;
        try {
            inserted = jdbc.update("""
                    INSERT INTO payment_inbox (request_id, tenant_id, payload, status, attempts, created_at, updated_at)
                    VALUES (?, ?, ?, 'PENDING', 0, ?, ?)
                    ON CONFLICT (request_id) DO NOTHING
                    """, idempotencyKey, tenantId, toJson(request), now, now);
        } catch (DataIntegrityViolationException e) {
            // Дубликат по request_id: гонка двух INSERT с одним ключом.
            // ON CONFLICT обычно гасит это на уровне SQL, но ловим и здесь —
            // поведение одинаково и при исключении, и при inserted == 0.
            log.debug("duplicate request_id in inbox: {}", idempotencyKey);
            inserted = 0;
        }
        if (inserted > 0) {
            metrics.counter(PaymentMetrics.INBOX_ACCEPTED).increment();
            return new AcceptResult(idempotencyKey, STATE_ACCEPTED, null);
        }
        // Ретрай того же ключа: возвращаем сохранённый результат
        InboxEntry existing = inboxRepo.findByRequestId(idempotencyKey).orElseThrow();
        if (InboxStatus.DONE.equals(existing.status()) && existing.resultPaymentId() != null) {
            return new AcceptResult(idempotencyKey, STATE_DONE, existing.resultPaymentId());
        }
        metrics.counter(PaymentMetrics.INBOX_DEDUP_PENDING).increment();
        return new AcceptResult(idempotencyKey, STATE_ACCEPTED, null);
    }

    /**
     * Сериализует протокольный запрос в JSON для хранения в inbox.
     *
     * @param request протокольный запрос
     * @return JSON-строка payload
     */
    static String toJson(CreatePaymentRequest request) {
        try {
            return JsonFormat.printer().print(request);
        } catch (Exception e) {
            throw new IllegalStateException("payload serialization failed", e);
        }
    }

    /**
     * Десериализует payload inbox обратно в протокольный запрос.
     *
     * @param json JSON-строка payload
     * @return протокольный запрос
     */
    static CreatePaymentRequest fromJson(String json) {
        try {
            var builder = CreatePaymentRequest.newBuilder();
            JsonFormat.parser().ignoringUnknownFields().merge(json, builder);
            return builder.build();
        } catch (Exception e) {
            throw new IllegalStateException("payload deserialization failed", e);
        }
    }
}
