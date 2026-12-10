package com.example.payment.server;

import io.grpc.BindableService;
import io.grpc.ServerServiceDefinition;
import io.grpc.health.v1.HealthCheckResponse;
import io.grpc.protobuf.services.HealthStatusManager;
import jakarta.annotation.PreDestroy;
import org.springframework.grpc.server.service.GrpcService;

/**
 * Реализация grpc.health.v1.Health поверх grpc-services HealthStatusManager:
 * getHealthService() возвращает BindableService - делегируем bindService()
 * целиком, общий менеджер хранит статус и статус-переходы (check/watch).
 */
@GrpcService
public class GrpcHealthService implements BindableService {

    private final BindableService delegate;
    private final HealthStatusManager manager;

    public GrpcHealthService(HealthStatusManager manager) {
        this.manager = manager;
        this.delegate = manager.getHealthService();
        manager.setStatus("", HealthCheckResponse.ServingStatus.SERVING);
    }

    @PreDestroy
    void notServing() {
        manager.clearStatus("");
    }

    @Override
    public ServerServiceDefinition bindService() {
        return delegate.bindService();
    }
}
