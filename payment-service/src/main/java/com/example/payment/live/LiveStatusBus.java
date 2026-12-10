package com.example.payment.live;

import java.util.UUID;

/**
 * Шина live-статусов: публикует смену статуса операции для всех реплик.
 */
public interface LiveStatusBus {

    /**
     * Публикует статус операции в шину.
     *
     * @param tenantId  тенант операции
     * @param requestId ключ идемпотентности
     * @param status    итоговый статус (COMPLETED/FAILED)
     * @param paymentId идентификатор платежа или null
     */
    void publish(String tenantId, String requestId, String status, UUID paymentId);
}
