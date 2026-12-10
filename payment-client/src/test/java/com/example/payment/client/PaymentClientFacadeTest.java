package com.example.payment.client;

import com.example.payment.v1.CreatePaymentRequest;
import com.example.payment.v1.CreatePaymentResponse;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;

/**
 * Юнит-тесты фасада: деградация по UNAVAILABLE/DEADLINE_EXCEEDED,
 * проброс неизвестных ошибок. Circuit breaker здесь не тестируется:
 * аннотация @CircuitBreaker инертна без Spring AOP-контекста.
 */
class PaymentClientFacadeTest {

    private PaymentGateway gateway;
    private PaymentClientFacade facade;

    @BeforeEach
    void setUp() {
        gateway = mock(PaymentGateway.class);
        facade = new PaymentClientFacade(gateway, new SimpleMeterRegistry(),
                new PaymentClientProps(Duration.ofSeconds(2), null));
    }

    private CreatePaymentRequest request() {
        return CreatePaymentRequest.newBuilder()
                .setTenantId("t1").setCurrency("RUB").setAmountMinor(100).build();
    }

    private CompletableFuture<CreatePaymentResponse> failed(Throwable t) {
        return CompletableFuture.failedFuture(t);
    }

    @Test
    @DisplayName("UNAVAILABLE -> деградированный Outcome без исключения")
    void unavailableMappedToDegraded() {
        when(gateway.createPayment(any(), anyString(), any()))
                .thenReturn(failed(new StatusRuntimeException(Status.UNAVAILABLE.withDescription("down"))));

        PaymentClientFacade.Outcome outcome =
                facade.createPayment(request(), "k1", Duration.ofSeconds(1)).join();

        assertTrue(outcome.degraded());
        assertNull(outcome.response());
    }

    @Test
    @DisplayName("DEADLINE_EXCEEDED -> деградированный Outcome без исключения")
    void timeoutMappedToDegraded() {
        when(gateway.createPayment(any(), anyString(), any()))
                .thenReturn(failed(new StatusRuntimeException(Status.DEADLINE_EXCEEDED.withDescription("timeout"))));

        PaymentClientFacade.Outcome outcome =
                facade.createPayment(request(), "k1", Duration.ofSeconds(1)).join();

        assertTrue(outcome.degraded());
        assertNull(outcome.response());
    }

    @Test
    @DisplayName("неизвестная ошибка пробрасывается наружу, деградации нет")
    void unknownErrorRethrown() {
        when(gateway.createPayment(any(), anyString(), any()))
                .thenReturn(failed(CallNotPermittedException.createCallNotPermittedException(
                        CircuitBreaker.of("test", CircuitBreakerConfig.ofDefaults()))));

        assertThrows(CompletionException.class,
                () -> facade.createPayment(request(), "k1", Duration.ofSeconds(1)).join());
    }
}
