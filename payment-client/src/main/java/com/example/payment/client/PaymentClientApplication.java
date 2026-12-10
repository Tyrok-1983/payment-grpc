package com.example.payment.client;

import io.grpc.ManagedChannelBuilder;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.grpc.client.GrpcChannelBuilderCustomizer;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Демонстрационный клиент сервиса платежей: идемпотентный вызов,
 * ретрай по service config (только UNAVAILABLE), circuit breaker и деградация.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class PaymentClientApplication {

    /**
     * Запуск клиента.
     *
     * @param args аргументы командной строки
     */
    public static void main(String[] args) {
        SpringApplication.run(PaymentClientApplication.class, args);
    }

    /**
     * Настройка канала payment-server: retry policy по gRPC-спеке
     * (только UNAVAILABLE - безопасно благодаря идемпотентности) и keepalive.
     * Дженерик-метод бина: граница T extends ManagedChannelBuilder<T> даёт
     * доступ ко всем методам билдера без cast и instanceof.
     *
     * @return кастомайзер канала
     */
    @Bean
    <T extends ManagedChannelBuilder<T>> GrpcChannelBuilderCustomizer<T> paymentChannel() {
        return (channelName, builder) -> {
            if (!Channels.PAYMENT_SERVER.equals(channelName)) {
                return;
            }
            builder.defaultServiceConfig(Map.of("methodConfig", List.of(createPaymentMethodConfig())))
                    .enableRetry()
                    .keepAliveTime(30, TimeUnit.SECONDS)
                    .keepAliveTimeout(10, TimeUnit.SECONDS)
                    .keepAliveWithoutCalls(true);
        };
    }

    /**
     * Service config метода CreatePayment: ретрай до 3 попыток с экспоненциальной
     * задержкой, только по UNAVAILABLE - повтор безопасен благодаря идемпотентности.
     *
     * @return метод-конфиг в виде gRPC service config (JSON-совместимая карта)
     */
    private static Map<String, ?> createPaymentMethodConfig() {
        Map<String, ?> retryPolicy = Map.of(
                "maxAttempts", 3,
                "initialBackoff", "0.2s",
                "maxBackoff", "1s",
                "backoffMultiplier", 2.0,
                "retryableStatusCodes", List.of("UNAVAILABLE"));
        return Map.of(
                "name", List.of(Map.of("service", "payment.v1.PaymentService", "method", "CreatePayment")),
                "retryPolicy", retryPolicy);
    }
}
