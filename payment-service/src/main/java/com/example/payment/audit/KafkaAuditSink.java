package com.example.payment.audit;

import com.example.payment.config.PaymentProps;
import com.example.payment.metrics.PaymentMetrics;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.Deque;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

/**
 * Kafka-приёмник аудита. Контракт: сбой публикации не ломает основной поток.
 * Устойчивость: Retry (экспоненциальный бэкофф с джиттером) обёрнут вокруг
 * CircuitBreaker вокруг kafka.send. Оба слоя смотрят на асинхронный исход
 * через executeCompletionStage: сбой доставки из future учитывается и ретраем,
 * и брейкером (иначе цепь никогда не открылась бы). Открытая цепь роняет
 * вызов мгновенно (CallNotPermittedException): мёртвый брокер не долбится,
 * событие сразу в fallback. Fallback-буфер - крайняя ступень деградации
 * после исчерпания ретраев, факт потери фиксируется метрикой.
 * ObjectMapper инжектится из Spring (Jackson 3): конфигурация сериализации
 * одна на приложение.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KafkaAuditSink implements AuditPublisher {

    private final KafkaTemplate<String, String> kafka;
    private final PaymentProps props;
    private final MeterRegistry metrics;
    private final ObjectMapper mapper;
    private final RetryRegistry retryRegistry;
    private final CircuitBreakerRegistry breakerRegistry;

    private final Deque<String> fallback = new ConcurrentLinkedDeque<>();
    private Retry retry;
    private CircuitBreaker breaker;
    private ScheduledExecutorService retryScheduler;

    /**
     * Инициализация Retry и CircuitBreaker по конфигурации application.yml
     * (инстанс "auditKafka" в resilience4j.retry / resilience4j.circuitbreaker)
     * и выделенного планировщика: бэкофф ретраев исполняется на нём,
     * нити основного потока не блокируются.
     */
    @PostConstruct
    void init() {
        retry = retryRegistry.retry("auditKafka");
        breaker = breakerRegistry.circuitBreaker("auditKafka");
        retryScheduler = Executors.newScheduledThreadPool(1, r -> {
            Thread t = new Thread(r, "audit-retry-scheduler");
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * Останавливает планировщик ретраев.
     */
    @PreDestroy
    void stop() {
        if (retryScheduler != null) {
            retryScheduler.shutdown();
        }
    }

    @Override
    public void publish(AuditEvent event) {
        String json = toJson(event);
        try {
            // Retry снаружи, CB внутри: каждая попытка проходит через брейкер,
            // оба декорируют CompletionStage - асинхронный сбой виден обоим.
            CompletionStage<?> stage = retry.executeCompletionStage(
                    retryScheduler,
                    () -> breaker.executeCompletionStage(
                            () -> kafka.send(props.audit().topic(), event.tenantId(), json)));
            stage.whenComplete((meta, ex) -> {
                if (ex != null) {
                    offerFallback(json);
                }
            });
        } catch (Exception e) {
            offerFallback(json);
        }
    }

    /**
     * Кладёт событие в fallback-буфер: лимит из properties, факт потери
     * фиксируется метрикой независимо от того, поместилось ли событие.
     *
     * @param json сериализованное событие
     */
    private void offerFallback(String json) {
        metrics.counter(PaymentMetrics.AUDIT_DROPPED).increment();
        if (fallback.size() < props.audit().fallbackLimit()) {
            fallback.add(json);
        }
    }

    /**
     * Сериализует событие аудита; падение сериализации не считается ошибкой
     * публикации - храним читаемую строковую форму как запасной формат.
     *
     * @param event событие
     * @return JSON или строковое представление
     */
    private String toJson(AuditEvent event) {
        try {
            return mapper.writeValueAsString(event);
        } catch (Exception e) {
            return String.valueOf(event);
        }
    }

    /**
     * Извлекает накопленные в fallback-буфере события (для тестов и диагностики).
     *
     * @return снимок буфера
     */
    public Deque<String> fallbackSnapshot() {
        return fallback;
    }
}
