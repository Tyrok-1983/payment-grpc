package com.example.payment.v1;

import com.google.protobuf.util.JsonFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Этап 9: старые сериализованные сообщения читаются новым кодом без ошибок.
 * Поле correlation_id (номер 5) добавлено после выпуска v1 - клиент v1 шлёт
 * payload без него, новый код обязан читать такое сообщение.
 */
class SchemaEvolutionTest {

    @Test
    @DisplayName("payload v1 без correlation_id читается новым кодом")
    void oldPayloadWithoutNewFieldReadsFine() throws Exception {
        String legacyJson = """
                {"tenant_id":"t1","currency":"RUB","amount_minor":"1000","description":"old"}
                """;
        CreatePaymentRequest.Builder builder = CreatePaymentRequest.newBuilder();
        JsonFormat.parser().ignoringUnknownFields().merge(legacyJson, builder);
        CreatePaymentRequest parsed = builder.build();

        assertEquals("t1", parsed.getTenantId());
        assertEquals(1000, parsed.getAmountMinor());
        assertTrue(parsed.getCorrelationId().isEmpty());
    }

    @Test
    @DisplayName("новое поле не ломает разбор старым форматом: unknown field игнорируется")
    void unknownFieldsIgnored() throws Exception {
        String futureJson = """
                {"tenant_id":"t2","currency":"USD","amount_minor":"5","correlation_id":"c1","future_field_x":42}
                """;
        CreatePaymentRequest.Builder builder = CreatePaymentRequest.newBuilder();
        JsonFormat.parser().ignoringUnknownFields().merge(futureJson, builder);
        CreatePaymentRequest parsed = builder.build();

        assertEquals("c1", parsed.getCorrelationId());
        assertEquals(5, parsed.getAmountMinor());
    }
}
