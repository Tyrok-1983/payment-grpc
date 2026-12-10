package com.example.payment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Точка входа сервиса учёта платежей.
 * Включает планировщик (outbox-релей, reconcile) и привязку конфигурации к properties.
 */
@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class PaymentApplication {

    /**
     * Запуск Spring Boot приложения.
     *
     * @param args аргументы командной строки
     */
    public static void main(String[] args) {
        SpringApplication.run(PaymentApplication.class, args);
    }
}
