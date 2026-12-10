package com.example.payment.config;

import io.grpc.protobuf.services.HealthStatusManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Стандартный gRPC Health Checking Protocol (grpc.health.v1).
 * Compose-оркестрация и балансировщики проверяют живость через healthcheck.
 */
@Configuration
public class GrpcServicesConfig {

    @Bean
    HealthStatusManager healthStatusManager() {
        return new HealthStatusManager();
    }
}
