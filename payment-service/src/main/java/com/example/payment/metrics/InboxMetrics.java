package com.example.payment.metrics;

import com.example.payment.inbox.InboxRepository;
import com.example.payment.inbox.InboxStatus;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

/**
 * Экспорт метрик состояния inbox: глубина очереди, возраст старейшей записи
 * и счётчики жизненного цикла записей (принято / обработано / отклонено).
 * Гауты кешируются и обновляются по расписанию: scrape Prometheus не должен
 * выполнять SQL-запросы (два COUNT и оконная выборка на каждый поллинг -
 * нагрузка на БД, растущая с числом сборщиков метрик).
 * Счётчики регистрируются заранее, при старте: Micrometer создаёт метр
 * лениво при первом инкременте, и до первого трафика серии отсутствовали бы
 * в экспорте - дашборд ловил бы "missing series" вместо честных нулей.
 * registry.counter идемпотентен: вызовы из InboxService/InboxProcessor с теми
 * же именем и тегами возвращают эти же метры, дубликатов не появляется.
 */
@Component
@RequiredArgsConstructor
public class InboxMetrics {

    private final InboxRepository inboxRepo;
    private final MeterRegistry registry;

    private volatile long pendingDepth;
    private volatile double oldestPendingHours;

    @PostConstruct
    void register() {
        registry.gauge("payment.inbox.depth", this, m -> m.pendingDepth);
        registry.gauge("payment.inbox.oldest_pending_hours", this, m -> m.oldestPendingHours);

        // Предварительная регистрация: серии существуют с нулями до первого трафика
        registry.counter(PaymentMetrics.INBOX_ACCEPTED);
        registry.counter(PaymentMetrics.INBOX_PROCESSED);
        registry.counter(PaymentMetrics.INBOX_DEDUP_PENDING);
        registry.counter(PaymentMetrics.INBOX_POISONED);
        registry.counter(PaymentMetrics.INBOX_REJECTED,
                PaymentMetrics.TAG_REASON, PaymentMetrics.REASON_INBOX_OVERFLOW);
        registry.counter(PaymentMetrics.INBOX_REJECTED,
                PaymentMetrics.TAG_REASON, PaymentMetrics.REASON_TENANT_CAP);

        refresh();
    }

    /** Обновляет кеш метрик по расписанию из properties. */
    @Scheduled(fixedDelayString = "${payment.metrics.refresh-interval-ms:15000}")
    void refresh() {
        pendingDepth = inboxRepo.countByStatus(InboxStatus.PENDING);
        Double oldest = inboxRepo.oldestPendingAgeHours();
        oldestPendingHours = oldest == null ? 0.0 : oldest;
    }
}
