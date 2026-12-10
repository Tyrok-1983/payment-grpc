package com.example.payment.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Включает планировщик Spring: без него @Scheduled-методы
 * OutboxRelay, ReconcileJob и InboxMetrics молча не выполняются.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
