package com.example.payment.inbox;

import com.example.payment.audit.AuditEvent;
import com.example.payment.audit.AuditPublisher;
import com.example.payment.config.PaymentProps;
import com.example.payment.domain.OutboxEntry;
import com.example.payment.domain.OutboxRepository;
import com.example.payment.domain.Payment;
import com.example.payment.domain.PaymentEvent;
import com.example.payment.domain.PaymentEventRepository;
import com.example.payment.domain.PaymentRepository;
import com.example.payment.live.LiveStatusBus;
import com.example.payment.metrics.PaymentMetrics;
import com.example.payment.v1.CreatePaymentRequest;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Воркер durable inbox. Одной транзакцией: claim записи (FOR UPDATE SKIP LOCKED),
 * создание платежа, события, outbox и обновление статуса inbox - атомарно.
 * Обработка идемпотентна (at-least-once): повторный вызов не дублирует платёж,
 * т.к. статус записи меняется в той же транзакции.
 * Неудачные попытки уходят в бэкофф: exponential backoff от poll-interval
 * с потолком, claim не забирает записи с будущим next_attempt_at -
 * ядовитый payload не перебирается на полной скорости.
 *
 * Воркеры - виртуальные потоки: их работа почти целиком состоит из блокирующих
 * JDBC-вызовов, которые на виртуальных потоках не держат платформенную нить.
 * Фиксированный пул ограничивает конкуренцию за БД ровно как раньше -
 * свойство worker-pool-size сохраняет семантику, меняется только носитель.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InboxProcessor {

    /** Итоговый статус платежа, создаваемого успешной обработкой inbox. */
    static final String PAYMENT_STATUS_COMPLETED = "COMPLETED";

    /** Потолок бэкоффа: сколько базовых интервалов в максимум. */
    private static final long BACKOFF_MAX_STEPS = 10;

    /** Результат обработки записи: статус и идентификатор платежа. */
    public record Outcome(String tenantId, String requestId, String status, UUID paymentId) {}

    private final TransactionTemplate tx;
    private final JdbcTemplate jdbc;
    private final InboxRepository inboxRepo;
    private final PaymentRepository payments;
    private final PaymentEventRepository events;
    private final OutboxRepository outboxRepo;
    private final PaymentProps props;
    private final LiveStatusBus bus;
    private final AuditPublisher audit;
    private final MeterRegistry metrics;

    private final AtomicBoolean closed = new AtomicBoolean(false);
    private ExecutorService workers;

    /**
     * Запускает пул воркеров обработки inbox.
     */
    @PostConstruct
    void start() {
        int pool = Math.max(1, props.inbox().workerPoolSize());
        // Виртуальные потоки: блокирующий JDBC не занимает платформенную нить.
        // Фиксированный размер пула сохраняет ограничение конкуренции за БД.
        workers = Executors.newFixedThreadPool(pool,
                Thread.ofVirtual().name("inbox-worker-", 0).factory());
        for (int i = 0; i < pool; i++) {
            workers.submit(this::loop);
        }
    }

    /**
     * Останавливает пул воркеров.
     */
    @PreDestroy
    void stop() {
        closed.set(true);
        if (workers != null) {
            workers.shutdown();
        }
    }

    private void loop() {
        while (!closed.get()) {
            Outcome outcome = null;
            try {
                outcome = processOne();
            } catch (Exception e) {
                log.error("inbox processing error", e);
            }
            if (outcome == null) {
                sleep(props.inbox().pollInterval());
            } else {
                // После commit: live-статус подписчикам + аудит.
                // Единственная точка публикации - afterCommit(): два места
                // ниже не расходятся и не дублируют логику.
                afterCommit(outcome);
            }
        }
    }

    /**
     * Побочные эффекты после commit транзакции: live-статус подписчикам
     * и аудит. Вынесено из транзакции: если commit успешен, внешние системы
     * узнают об исходе операции. Не атомарно с БД - ок.
     *
     * @param outcome результат обработки записи
     */
    void afterCommit(Outcome outcome) {
        bus.publish(outcome.tenantId(), outcome.requestId(), outcome.status(), outcome.paymentId());
        audit.publish(new AuditEvent(Instant.now(), outcome.tenantId(),
                "PROCESS_PAYMENT", outcome.requestId(), outcome.status()));
    }

    private void sleep(Duration d) {
        try {
            Thread.sleep(d.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Обрабатывает одну запись inbox в одной транзакции.
     * claim пропускает записи с будущим next_attempt_at (бэкофф ретраев).
     *
     * @return результат обработки или null, если очередь пуста
     */
    Outcome processOne() {
        return tx.execute(status -> {
            // status = 'PENDING' и next_attempt_at в SQL - контракт схемы
            List<String> keys = jdbc.query("""
                    SELECT request_id FROM payment_inbox WHERE status = 'PENDING'
                    AND (next_attempt_at IS NULL OR next_attempt_at <= ?)
                    ORDER BY created_at LIMIT 1 FOR UPDATE SKIP LOCKED
                    """, (rs, n) -> rs.getString(1), Timestamp.from(Instant.now()));
            if (keys.isEmpty()) {
                return null;
            }
            String key = keys.getFirst();
            InboxEntry entry = inboxRepo.findById(key).orElseThrow();
            Instant now = Instant.now();
            CreatePaymentRequest req;
            try {
                req = InboxService.fromJson(entry.payload());
            } catch (RuntimeException e) {
                fail(entry, e.getMessage(), now);
                return new Outcome(entry.tenantId(), entry.requestId(), InboxStatus.FAILED, null);
            }
            if (!props.supportsCurrency(req.getCurrency())) {
                fail(entry, "unsupported currency: " + req.getCurrency(), now);
                return new Outcome(entry.tenantId(), entry.requestId(), InboxStatus.FAILED, null);
            }

            UUID paymentId = UUID.randomUUID();
            payments.save(Payment.newPayment(paymentId, entry.tenantId(), entry.requestId(),
                    req.getCurrency(), req.getAmountMinor(), PAYMENT_STATUS_COMPLETED, now, now));
            String payload = entry.payload();
            events.save(new PaymentEvent(null, paymentId, "CREATED", now, payload));
            events.save(new PaymentEvent(null, paymentId, "COMPLETED", now, payload));
            // Outbox - та же транзакция: событие в Kafka атомарно с операцией
            outboxRepo.save(new OutboxEntry(null, paymentId, "PAYMENT_COMPLETED", payload, false, now));
            inboxRepo.complete(entry.requestId(), InboxStatus.DONE, paymentId, now);
            metrics.counter(PaymentMetrics.INBOX_PROCESSED).increment();
            return new Outcome(entry.tenantId(), entry.requestId(), PAYMENT_STATUS_COMPLETED, paymentId);
        });
    }

    private void fail(InboxEntry entry, String error, Instant now) {
        String next = entry.attempts() + 1 >= props.inbox().maxAttempts()
                ? InboxStatus.FAILED : InboxStatus.PENDING;
        inboxRepo.recordFailure(entry.requestId(), next, error, backoffAfter(entry), now);
        if (InboxStatus.FAILED.equals(next)) {
            metrics.counter(PaymentMetrics.INBOX_POISONED).increment();
            log.error("inbox entry {} marked FAILED after {} attempts: {}",
                    entry.requestId(), entry.attempts() + 1, error);
        }
    }

    /**
     * Экспоненциальный бэкофф: pollInterval * 2^attempts с потолком.
     *
     * @param entry обрабатываемая запись
     * @return время следующей попытки
     */
    private Instant backoffAfter(InboxEntry entry) {
        long steps = Math.min(entry.attempts() + 1, BACKOFF_MAX_STEPS);
        return Instant.now().plus(props.inbox().pollInterval().multipliedBy(1L << steps));
    }
}
