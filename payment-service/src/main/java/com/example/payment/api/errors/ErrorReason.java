package com.example.payment.api.errors;

import io.grpc.Status;

/**
 * Машиночитаемые причины ошибок домена и их gRPC-коды.
 * Значение reason уходит клиенту в ErrorInfo, код - в статус ответа.
 */
public enum ErrorReason {

    /** Ошибка валидации запроса. */
    VALIDATION_FAILED(Status.Code.INVALID_ARGUMENT),

    /** Отсутствует metadata-заголовок x-idempotency-key. */
    IDEMPOTENCY_KEY_REQUIRED(Status.Code.INVALID_ARGUMENT),

    /** Валюта не входит в справочник тенанта. */
    CURRENCY_NOT_SUPPORTED(Status.Code.FAILED_PRECONDITION),

    /** Платёж не найден. */
    PAYMENT_NOT_FOUND(Status.Code.NOT_FOUND),

    /** Общая очередь inbox переполнена. */
    INBOX_OVERFLOW(Status.Code.RESOURCE_EXHAUSTED),

    /** Превышен лимит операций тенанта в inbox. */
    TENANT_CAP_EXCEEDED(Status.Code.RESOURCE_EXHAUSTED);

    /** gRPC-код, в который маппится причина. */
    public final Status.Code grpcCode;

    ErrorReason(Status.Code grpcCode) {
        this.grpcCode = grpcCode;
    }
}
