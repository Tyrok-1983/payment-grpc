package com.example.payment.server;

import io.grpc.BindableService;
import io.grpc.ServerServiceDefinition;
import io.grpc.protobuf.services.ProtoReflectionService;
import org.springframework.grpc.server.service.GrpcService;

/**
 * Server reflection: grpcurl вызывает сервис без сгенерированного клиента.
 * Если ваша версия spring-grpc включает reflection автоматически, запуск
 * упадёт с дубликатом grpc.reflection.* - тогда удалите этот бин.
 */
@GrpcService
public class GrpcReflectionService implements BindableService {

    private final BindableService delegate = ProtoReflectionService.newInstance();

    @Override
    public ServerServiceDefinition bindService() {
        return delegate.bindService();
    }
}
