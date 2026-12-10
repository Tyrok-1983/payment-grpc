package com.example.payment.domain;

import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * Репозиторий платежей.
 */
@Repository
public interface PaymentRepository extends CrudRepository<Payment, UUID> {
}
