package com.example.payment.v1;

import io.grpc.Metadata;

/**
 * Имена metadata-заголовков контракта payment.v1. Единая точка для клиента
 * и сервера: рассинхрон строк здесь ломает идемпотентность (сервер не увидит
 * ключ и создаст второй платёж).
 */
public final class GrpcMetadata {

    /** Тенант вызывающей стороны. */
    public static final Metadata.Key<String> TENANT =
            Metadata.Key.of("x-tenant-id", Metadata.ASCII_STRING_MARSHALLER);

    /** Клиентский request id - ключ идемпотентности. */
    public static final Metadata.Key<String> IDEMPOTENCY_KEY =
            Metadata.Key.of("x-idempotency-key", Metadata.ASCII_STRING_MARSHALLER);

    private GrpcMetadata() {
    }
}
