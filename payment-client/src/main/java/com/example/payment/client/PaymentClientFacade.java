package com.example.payment.client;

import com.example.payment.v1.CreatePaymentRequest;
import com.example.payment.v1.CreatePaymentResponse;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.function.Function;

/**
 * Фасад с circuit breaker (аннотация из resilience4j-spring-boot4, пороги в yml)
 * и graceful degradation. Синхронный отказ breaker'а ловит fallback-метод;
 * асинхронные ошибки канала (UNAVAILABLE, DEADLINE_EXCEEDED) маппятся в
 * деградированный результат внутри handle - future не бросает исключений наружу.
 * Дедлайн null -> значение из конфигурации. Исключение из внутреннего future
 * приходит в handle обёрнутым в CompletionException, поэтому перед instanceof
 * первопричина распаковывается.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentClientFacade {

    /** Дедлайн по умолчанию, если не задан ни аргументом, ни конфигурацией. */
    private static final Duration DEFAULT_DEADLINE = Duration.ofSeconds(2);

    /** Результат вызова: ответ сервиса или признак деградации. */
    public record Outcome(CreatePaymentResponse response, boolean degraded) {}

    private final PaymentGateway gateway;
    private final MeterRegistry metrics;
    private final PaymentClientProps props;

    /**
     * Создаёт платёж с защитой circuit breaker и обработкой отказов.
     *
     * @param request        протокольный запрос
     * @param idempotencyKey ключ идемпотентности
     * @param deadline       дедлайн вызова; null -> из конфигурации
     * @return future с результатом (response или degraded)
     */
    @CircuitBreaker(name = "payment-service", fallbackMethod = "fallback")
    public CompletableFuture<Outcome> createPayment(CreatePaymentRequest request,
                                                    String idempotencyKey,
                                                    Duration deadline) {
        Duration effectiveDeadline = Objects.requireNonNullElse(deadline,
                Objects.requireNonNullElse(props.deadline(), DEFAULT_DEADLINE));
        // thenCompose(Function.identity()) - канонический способ развернуть
        // вложенный CompletionStage: отдельный класс-мост не нужен.
        return CompletableFuture
                .supplyAsync(() -> gateway.createPayment(request, idempotencyKey, effectiveDeadline))
                .thenCompose(Function.identity())
                .handle(this::toOutcome);
    }

    /**
     * Превращает исход вызова в Outcome: успех -> ответ, отказы канала -> деградация.
     *
     * @param resp ответ сервиса или null
     * @param err  исключение или null
     * @return Outcome
     */
    private Outcome toOutcome(CreatePaymentResponse resp, Throwable err) {
        if (err == null) {
            return new Outcome(resp, false);
        }
        Throwable cause = unwrap(err);
        if (cause instanceof StatusRuntimeException sre
                && (sre.getStatus().getCode() == Status.Code.UNAVAILABLE
                || sre.getStatus().getCode() == Status.Code.DEADLINE_EXCEEDED)) {
            metrics.counter("payment.client.degraded",
                    "reason", sre.getStatus().getCode().name()).increment();
            log.warn("degradation: {} (ретрай безопасен - ключ идемпотентности)", cause.getMessage());
            return new Outcome(null, true);
        }
        // Неизвестная ошибка - наружу, деградировать не обязаны.
        throw new CompletionException(cause);
    }

    /**
     * Fallback аннотации: сработает при синхронном отказе breaker'а (OPEN).
     *
     * @param request протокольный запрос
     * @param key     ключ идемпотентности
     * @param dl      дедлайн
     * @param e       исключение breaker'а
     * @return деградированный результат
     */
    private CompletableFuture<Outcome> fallback(CreatePaymentRequest request, String key,
                                                Duration dl, CallNotPermittedException e) {
        metrics.counter("payment.client.degraded", "reason", "CIRCUIT_OPEN").increment();
        log.warn("circuit breaker OPEN -> graceful degradation, key={}", key);
        return CompletableFuture.completedFuture(new Outcome(null, true));
    }

    /**
     * Распаковывает цепочку CompletionException/ExecutionException
     * до первопричины, чтобы instanceof работал на реальном исключении.
     *
     * @param t пришедшее в handle исключение
     * @return первопричина (или исходный throwable, если обёртки нет)
     */
    private static Throwable unwrap(Throwable t) {
        while ((t instanceof CompletionException || t instanceof ExecutionException)
                && t.getCause() != null) {
            t = t.getCause();
        }
        return t;
    }
}
