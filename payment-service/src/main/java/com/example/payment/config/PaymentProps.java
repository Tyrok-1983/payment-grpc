package com.example.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * Конфигурация сервиса. Единственный источник настроек - properties:
 * пороги, интервалы, топики и лимиты задаются только в application.yml.
 * Компактный конструктор делает список валют иммутабельным и null-безопасным:
 * случайная мутация или null из yml ловятся при старте, а не в рантайме.
 */
@ConfigurationProperties(prefix = "payment")
public record PaymentProps(
        List<String> currencies,
        Inbox inbox,
        Outbox outbox,
        Live live,
        Reconcile reconcile,
        Audit audit) {

    public PaymentProps {
        currencies = currencies == null ? List.of() : List.copyOf(currencies);
    }

    /**
     * Проверяет, что валюта входит в справочник. Единая точка проверки:
     * вызовы в InboxService и InboxProcessor не могут разъехаться.
     *
     * @param currency проверяемый код валюты
     * @return true, если валюта поддерживается
     */
    public boolean supportsCurrency(String currency) {
        return currency != null && currencies.contains(currency);
    }

    /** Настройки durable inbox: глубина, лимит тенанта, пул воркеров, ретраи. */
    public record Inbox(int maxDepth, int perTenantCap, int workerPoolSize,
                        Duration pollInterval, int maxAttempts) {}

    /** Настройки outbox: включение, размер партии, интервал релея, топик Kafka. */
    public record Outbox(boolean enabled, int batchSize, long relayIntervalMs, String topic) {}

    /** Настройки live-статусов: буфер сессии и Redis-канал pub/sub. */
    public record Live(int sessionBuffer, String redisChannel) {}

    /** Интервал сверки inbox/payment, миллисекунды. */
    public record Reconcile(long intervalMs) {}

    /** Настройки аудита: топик Kafka и лимит fallback-буфера в памяти. */
    public record Audit(String topic, int fallbackLimit) {}
}
