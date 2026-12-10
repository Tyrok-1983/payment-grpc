package com.example.payment.client;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Конфигурация клиента: дедлайн вызова по умолчанию и пороги resilience.
 */
@ConfigurationProperties(prefix = "payment.client")
public record PaymentClientProps(Duration deadline, Resilience resilience) {

    /** Пороги circuit breaker (дублируют yml-конфиг instance для документации). */
    public record Resilience(int slidingWindowSize, double failureRateThreshold,
                             int minimumNumberOfCalls, Duration waitDuration) {}
}
