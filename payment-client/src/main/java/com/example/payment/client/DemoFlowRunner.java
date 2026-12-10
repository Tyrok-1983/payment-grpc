package com.example.payment.client;

import com.example.payment.v1.CreatePaymentRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Демонстрационный сценарий (включается свойством payment.client.demo):
 * обычный вызов и ретрай тем же ключом - в логе видно, что идемпотентность
 * возвращает тот же результат. Дедлайн берётся из конфигурации клиента.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(value = "payment.client.demo", havingValue = "true")
public class DemoFlowRunner implements ApplicationRunner {

    private final PaymentClientFacade facade;
    private final PaymentClientProps props;

    @Override
    public void run(ApplicationArguments args) {
        String key = "demo-" + UUID.randomUUID();
        CreatePaymentRequest request = CreatePaymentRequest.newBuilder()
                .setTenantId("demo-tenant").setCurrency("RUB").setAmountMinor(42_500)
                .setCorrelationId("demo-correlation").build();

        log.info("create -> {}", join(facade.createPayment(request, key, props.deadline())));

        // Ретрай тем же ключом: сервис вернёт тот же результат (DONE/идемпотентность)
        log.info("retry same key -> {}", join(facade.createPayment(request, key, props.deadline())));
    }

    /**
     * Синхронно ждёт результат, корректно восстанавливая interrupt.
     *
     * @param future future с результатом
     * @param <T>    тип результата
     * @return результат вызова
     */
    private static <T> T join(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw e;
        }
    }
}
