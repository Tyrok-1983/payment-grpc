package com.example.payment.inbox;

import org.springframework.data.jdbc.repository.query.Modifying;
import org.springframework.data.jdbc.repository.query.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Репозиторий durable inbox: счётчики лимитов, запись результата, возраст очереди.
 */
@Repository
public interface InboxRepository extends CrudRepository<InboxEntry, String> {

    /**
     * Число записей в заданном статусе (для лимита глубины очереди).
     *
     * @param status статус записи (PENDING/DONE/FAILED)
     * @return количество записей
     */
    long countByStatus(String status);

    /**
     * Число записей тенанта в заданном статусе (per-tenant cap).
     *
     * @param tenantId тенант
     * @param status   статус записи
     * @return количество записей тенанта
     */
    long countByTenantIdAndStatus(String tenantId, String status);

    /**
     * Завершает обработку записи: статус, результат, инкремент попыток.
     *
     * @param requestId ключ идемпотентности
     * @param status    новый статус
     * @param paymentId идентификатор созданного платежа
     * @param now       момент завершения
     * @return признак того, что запись найдена и обновлена
     */
    @Modifying
    @Query("""
            UPDATE payment_inbox SET status = :status, result_payment_id = :paymentId,
            attempts = attempts + 1, updated_at = :now WHERE request_id = :requestId
            """)
    boolean complete(@Param("requestId") String requestId,
                     @Param("status") String status,
                     @Param("paymentId") UUID paymentId,
                     @Param("now") Instant now);

    /**
     * Фиксирует неудачную попытку: инкремент, текст ошибки, новый статус и
     * время следующей попытки (бэкофф). Записи с будущим next_attempt_at
     * воркеры не подхватывают до его наступления.
     *
     * @param requestId      ключ идемпотентности
     * @param status         новый статус (PENDING для ретрая, FAILED для яда)
     * @param error          текст последней ошибки
     * @param nextAttemptAt  время следующей попытки
     * @param now            момент фиксации
     * @return признак того, что запись найдена и обновлена
     */
    @Modifying
    @Query("""
            UPDATE payment_inbox SET attempts = attempts + 1, last_error = :error, status = :status,
            next_attempt_at = :nextAttemptAt, updated_at = :now WHERE request_id = :requestId
            """)
    boolean recordFailure(@Param("requestId") String requestId,
                          @Param("status") String status,
                          @Param("error") String error,
                          @Param("nextAttemptAt") Instant nextAttemptAt,
                          @Param("now") Instant now);

    /**
     * Возраст самой старой записи в ожидании (часы) - метрика здоровья очереди.
     *
     * @return возраст в часах или null, если очередь пуста
     */
    @Query("""
            SELECT EXTRACT(EPOCH FROM (now() - min(created_at))) / 3600.0
            FROM payment_inbox WHERE status = 'PENDING'
            """)
    Double oldestPendingAgeHours();

    /**
     * Поиск записи по ключу идемпотентности.
     *
     * @param requestId ключ идемпотентности
     * @return запись или пусто
     */
    Optional<InboxEntry> findByRequestId(String requestId);
}
