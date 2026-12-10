package com.example.payment.client;

import com.example.payment.v1.CreatePaymentRequest;
import com.example.payment.v1.CreatePaymentResponse;

import java.time.Duration;
import java.util.concurrent.CompletionStage;

/**
 * Порт клиента к gRPC-сервису платежей. Абстракция упрощает подмену в тестах.
 */
public interface PaymentGateway {

    /**
     * Создаёт платёж с дедлайном и metadata-заголовками.
     *
     * @param request        протокольный запрос
     * @param idempotencyKey ключ идемпотентности
     * @param deadline       дедлайн вызова
     * @return future с ответом сервиса
     */
    CompletionStage<CreatePaymentResponse> createPayment(CreatePaymentRequest request,
                                                         String idempotencyKey,
                                                         Duration deadline);
}
