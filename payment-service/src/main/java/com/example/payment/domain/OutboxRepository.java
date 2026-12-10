package com.example.payment.domain;

import org.springframework.data.jdbc.repository.query.Modifying;
import org.springframework.data.jdbc.repository.query.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Репозиторий outbox: выборка неопубликованных записей и отметка публикации.
 */
@Repository
public interface OutboxRepository extends CrudRepository<OutboxEntry, Long> {

    /**
     * Очередная партия неопубликованных записей (в порядке возрастания id).
     *
     * @return до 100 записей, ожидающих публикации
     */
    List<OutboxEntry> findTop100ByPublishedFalseOrderByIdAsc();

    /**
     * Отмечает запись опубликованной.
     *
     * @param id идентификатор записи outbox
     */
    @Modifying
    @Query("UPDATE payment_outbox SET published = TRUE WHERE id = :id")
    void markPublished(Long id);
}
