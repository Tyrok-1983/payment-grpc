package com.example.payment.live;

/**
 * Сообщение шины live-статусов между репликами (JSON в Redis pub/sub).
 * tenantId null - рассылка всем, paymentId null - платёж ещё не создан.
 * JSON вместо позиционного протокола: значения полей с разделителями
 * и отсутствующие поля больше не ломают разбор.
 */
public record LiveStatusMessage(String tenantId, String requestId, String status, String paymentId) {
}
