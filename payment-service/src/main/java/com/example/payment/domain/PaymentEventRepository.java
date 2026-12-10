package com.example.payment.domain;

import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Репозиторий событий платежа.
 */
@Repository
public interface PaymentEventRepository extends CrudRepository<PaymentEvent, Long> {

    /**
     * История событий платежа в хронологическом порядке.
     *
     * @param paymentId идентификатор платежа
     * @return список событий по возрастанию времени
     */
    List<PaymentEvent> findByPaymentIdOrderByOccurredAtAsc(UUID paymentId);
}
