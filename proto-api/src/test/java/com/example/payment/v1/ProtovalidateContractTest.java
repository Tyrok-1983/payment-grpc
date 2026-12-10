package com.example.payment.v1;

import build.buf.protovalidate.exceptions.ValidationException;
import build.buf.protovalidate.ValidationResult;
import build.buf.protovalidate.Validator;
import build.buf.protovalidate.ValidatorFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Контрактные тесты: правила protovalidate из payment.proto реально работают.
 * Валидатор в 1.x абстрактный - создаётся только через фабрику.
 */
class ProtovalidateContractTest {

    /** Переиспользуемый потокобезопасный валидатор. */
    private static final Validator VALIDATOR = ValidatorFactory.newBuilder().build();

    @Test
    void validRequestPassesValidation() throws ValidationException {
        ValidationResult result = VALIDATOR.validate(CreatePaymentRequest.newBuilder()
                .setTenantId("tenant-1").setCurrency("RUB").setAmountMinor(42_500)
                .build());
        assertTrue(result.isSuccess());
    }

    @Test
    void invalidCurrencyRejected() throws ValidationException {
        ValidationResult result = VALIDATOR.validate(CreatePaymentRequest.newBuilder()
                .setTenantId("tenant-1").setCurrency("rub")
                .setAmountMinor(42_500)
                .build());
        assertFalse(result.isSuccess());
    }

    @Test
    void nonPositiveAmountRejected() throws ValidationException {
        ValidationResult result = VALIDATOR.validate(CreatePaymentRequest.newBuilder()
                .setTenantId("tenant-1").setCurrency("USD").setAmountMinor(0)
                .build());
        assertFalse(result.isSuccess());
    }

    @Test
    void blankTenantRejected() throws ValidationException {
        ValidationResult result = VALIDATOR.validate(CreatePaymentRequest.newBuilder()
                .setCurrency("RUB").setAmountMinor(1)
                .build());
        assertFalse(result.isSuccess());
    }
}
