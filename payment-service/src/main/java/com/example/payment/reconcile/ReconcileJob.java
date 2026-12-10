package com.example.payment.reconcile;

import com.example.payment.metrics.PaymentMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Периодическая сверка целостности: записи inbox DONE должны ссылаться
 * на существующие платежи, и наоборот. Расхождение - метрика и warning.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReconcileJob {

    private final JdbcTemplate jdbc;
    private final MeterRegistry metrics;

    /**
     * Такт сверки по расписанию из properties.
     */
    @Scheduled(fixedDelayString = "${payment.reconcile.interval-ms:300000}")
    public void reconcile() {
        Long orphans = jdbc.queryForObject("""
                SELECT count(*) FROM payment_inbox i WHERE i.status = 'DONE' AND i.result_payment_id IS NOT NULL
                AND NOT EXISTS (SELECT 1 FROM payment p WHERE p.payment_id = i.result_payment_id)
                """, Long.class);
        Long naked = jdbc.queryForObject("""
                SELECT count(*) FROM payment p WHERE p.request_id IS NOT NULL
                AND NOT EXISTS (SELECT 1 FROM payment_inbox i WHERE i.status = 'DONE'
                                AND i.result_payment_id = p.payment_id)
                """, Long.class);
        long orphanCount = orphans == null ? 0 : orphans;
        long nakedCount = naked == null ? 0 : naked;
        if (orphanCount > 0 || nakedCount > 0) {
            metrics.counter(PaymentMetrics.RECONCILE_MISMATCH,
                    PaymentMetrics.TAG_KIND, PaymentMetrics.KIND_INBOX_WITHOUT_PAYMENT).increment(orphanCount);
            metrics.counter(PaymentMetrics.RECONCILE_MISMATCH,
                    PaymentMetrics.TAG_KIND, PaymentMetrics.KIND_PAYMENT_WITHOUT_INBOX).increment(nakedCount);
            log.warn("reconcile mismatches: inbox_without_payment={}, payment_without_inbox={}",
                    orphanCount, nakedCount);
        }
    }
}
