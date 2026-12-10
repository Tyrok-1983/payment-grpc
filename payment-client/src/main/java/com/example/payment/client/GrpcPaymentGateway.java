package com.example.payment.client;

import com.example.payment.v1.CreatePaymentRequest;
import com.example.payment.v1.CreatePaymentResponse;
import com.example.payment.v1.GrpcMetadata;
import com.example.payment.v1.PaymentServiceGrpc;
import io.grpc.Metadata;
import io.grpc.stub.MetadataUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

/**
 * gRPC-реализация порта. Канал и базовый stub создаются один раз;
 * пер-колл настройки (дедлайн, заголовки) накладываются поверх stub
 * методами with*, которые возвращают новые неизменяемые объекты.
 * Retry policy - service config канала, задаётся кастомайзером.
 */
@Slf4j
@Component
public class GrpcPaymentGateway implements PaymentGateway {

    private final PaymentServiceGrpc.PaymentServiceFutureStub stub;

    /**
     * Создаёт шлюз: канал и базовый async-stub.
     *
     * @param channels фабрика каналов Spring gRPC
     */
    public GrpcPaymentGateway(GrpcChannelFactory channels) {
        this.stub = PaymentServiceGrpc.newFutureStub(channels.createChannel(Channels.PAYMENT_SERVER));
    }

    @Override
    public CompletionStage<CreatePaymentResponse> createPayment(CreatePaymentRequest request,
                                                                String idempotencyKey,
                                                                Duration deadline) {
        Metadata md = new Metadata();
        if (StringUtils.isNotBlank(idempotencyKey)) {
            md.put(GrpcMetadata.IDEMPOTENCY_KEY, idempotencyKey);
        }
        if (StringUtils.isNotBlank(request.getTenantId())) {
            md.put(GrpcMetadata.TENANT, request.getTenantId());
        }
        return GrpcFutures.toCompletableFuture(stub
                .withDeadlineAfter(deadline.toMillis(), TimeUnit.MILLISECONDS)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(md))
                .createPayment(request));
    }
}
