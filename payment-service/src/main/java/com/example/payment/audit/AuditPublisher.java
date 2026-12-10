package com.example.payment.audit;

/**
 * Публикатор аудита. Контракт: аудит не ломает основной поток.
 */
public interface AuditPublisher {

    /**
     * Публикует событие аудита.
     *
     * @param event событие
     */
    void publish(AuditEvent event);
}
