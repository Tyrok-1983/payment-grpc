package com.example.payment.config;

import io.grpc.Context;
import io.grpc.Metadata;

/**
 * Ключи контекста gRPC и имена metadata-заголовков.
 * Имена заголовков согласованы с proto-контрактом (x-idempotency-key обязателен).
 */
public final class GrpcContext {

    public static final Metadata.Key<String> TENANT_HEADER =
            Metadata.Key.of("x-tenant-id", Metadata.ASCII_STRING_MARSHALLER);
    public static final Metadata.Key<String> IDEMPOTENCY_HEADER =
            Metadata.Key.of("x-idempotency-key", Metadata.ASCII_STRING_MARSHALLER);

    public static final Context.Key<String> TENANT = Context.key("tenant");
    public static final Context.Key<String> IDEMPOTENCY_KEY = Context.key("idempotency-key");

    private GrpcContext() {
    }
}
