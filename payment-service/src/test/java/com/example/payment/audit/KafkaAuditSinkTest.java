package com.example.payment.audit;

import com.example.payment.config.PaymentProps;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.kafka.support.SendResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Юнит-тесты KafkaAuditSink: асинхронный сбой доставки ретраится трижды
 * и после исчерпания попадает в fallback; открытая цепь роняет публикацию
 * мгновенно, без единого похода к брокеру; успех не создаёт fallback.
 * В юнит-тесте @PostConstruct не вызывается - init() дёргаем руками.
 */
class KafkaAuditSinkTest {

    private KafkaTemplate<String, String> kafka;
    private SimpleMeterRegistry metrics;
    private PaymentProps props;

    @BeforeEach
    void setUp() {
        kafka = mock(KafkaTemplate.class);
        metrics = new SimpleMeterRegistry();
        props = new PaymentProps(
                List.of("RUB", "USD"),
                new PaymentProps.Inbox(10, 2, 1, Duration.ofMillis(10), 3),
                new PaymentProps.Outbox(true, 10, 500, "t"),
                new PaymentProps.Live(8, "ch"),
                new PaymentProps.Reconcile(1),
                new PaymentProps.Audit("audit", 100));
    }

    private KafkaAuditSink sink(CircuitBreakerRegistry cbr) {
        // wait-duration 1ms: ретраи не спят тест
        RetryConfig rc = RetryConfig.custom()
                .maxAttempts(3)
                .waitDuration(Duration.ofMillis(1))
                .ignoreExceptions(CallNotPermittedException.class)
                .build();
        KafkaAuditSink s = new KafkaAuditSink(kafka, props, metrics,
                new JsonMapper(), RetryRegistry.of(rc), cbr);
        s.init();
        return s;
    }

    private KafkaAuditSink sink() {
        return sink(CircuitBreakerRegistry.ofDefaults());
    }

    private AuditEvent event() {
        return new AuditEvent(Instant.now(), "t1", "PROCESS_PAYMENT", "k1", "COMPLETED");
    }

    @Test
    void asyncFailureRetriedThenFallsBack() {
        CompletableFuture<SendResult<String, String>> failed =
                CompletableFuture.failedFuture(new RuntimeException("broker down"));
        when(kafka.send(anyString(), anyString(), anyString())).thenReturn(failed);
        KafkaAuditSink s = sink();

        s.publish(event());

        // ретраи идут на retryScheduler асинхронно - ждём все три попытки
        await().atMost(Duration.ofSeconds(1)).untilAsserted(() ->
                verify(kafka, times(3)).send(eq("audit"), anyString(), anyString()));
        await().atMost(Duration.ofSeconds(1))
                .until(() -> !s.fallbackSnapshot().isEmpty());
        assertEquals(1, s.fallbackSnapshot().size());
        assertEquals(1.0, metrics.counter("payment.audit.dropped").count());
    }


    @Test
    void openCircuitSkipsBrokerAndFallsBackImmediately() {
        CircuitBreakerRegistry cbr = CircuitBreakerRegistry.ofDefaults();
        CircuitBreaker open = cbr.circuitBreaker("auditKafka");
        open.transitionToOpenState();
        KafkaAuditSink s = sink(cbr);

        s.publish(event());

        verify(kafka, never()).send(anyString(), anyString(), anyString());
        assertEquals(1, s.fallbackSnapshot().size());
        assertEquals(1.0, metrics.counter("payment.audit.dropped").count());
    }

    @Test
    void successDeliveredNoFallback() {
        // completedFuture отрабатывает whenComplete синхронно на вызывающем потоке
        CompletableFuture<SendResult<String, String>> ok =
                CompletableFuture.completedFuture(mock(SendResult.class));
        when(kafka.send(anyString(), anyString(), anyString())).thenReturn(ok);
        KafkaAuditSink s = sink();

        s.publish(event());

        verify(kafka, times(1)).send(eq("audit"), anyString(), anyString());
        assertTrue(s.fallbackSnapshot().isEmpty());
        assertEquals(0.0, metrics.counter("payment.audit.dropped").count());
    }
}
