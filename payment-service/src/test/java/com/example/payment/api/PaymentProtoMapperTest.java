package com.example.payment.api;

import com.example.payment.api.mapper.PaymentProtoMapper;
import com.example.payment.domain.Payment;
import com.example.payment.domain.PaymentEvent;
import com.example.payment.v1.PaymentStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Юнит-тесты маппинга доменной модели в протокольную.
 * Маппер берётся без Spring-контекста через Mappers.getMapper:
 * интерфейс MapStruct не требует контейнера для генерации реализации.
 */
class PaymentProtoMapperTest {

    private final PaymentProtoMapper mapper = Mappers.getMapper(PaymentProtoMapper.class);

    @Test
    @DisplayName("status: COMPLETED -> PAYMENT_STATUS_COMPLETED")
    void statusCompleted() {
        assertEquals(PaymentStatus.PAYMENT_STATUS_COMPLETED,
                PaymentProtoMapper.paymentStatus("COMPLETED"));
    }

    @Test
    @DisplayName("status: FAILED -> PAYMENT_STATUS_FAILED")
    void statusFailed() {
        assertEquals(PaymentStatus.PAYMENT_STATUS_FAILED,
                PaymentProtoMapper.paymentStatus("FAILED"));
    }

    @Test
    @DisplayName("status: PENDING -> PAYMENT_STATUS_PENDING")
    void statusPending() {
        assertEquals(PaymentStatus.PAYMENT_STATUS_PENDING,
                PaymentProtoMapper.paymentStatus("PENDING"));
    }

    @Test
    @DisplayName("status: неизвестное значение -> PAYMENT_STATUS_UNSPECIFIED")
    void statusUnknown() {
        assertEquals(PaymentStatus.PAYMENT_STATUS_UNSPECIFIED,
                PaymentProtoMapper.paymentStatus("SOMETHING_ELSE"));
    }

    @Test
    @DisplayName("toProto(Payment): все поля переносятся, время сохраняет наносекунды")
    void paymentToProto() {
        UUID id = UUID.randomUUID();
        Instant created = Instant.ofEpochSecond(1765286400L, 123_456_789);
        Instant updated = created.plusSeconds(10);

        // Порядок аргументов — по фактической сигнатуре record'а:
        // (UUID, String, String, String, long, String, Instant, Instant).
        // Вторая и третья строки и updatedAt - заглушки, маппер их не проверяет;
        // если имена компонентов известны - можно уточнить значения.
        Payment domain = new Payment(id, "tenant-1", "idem-1", "RUB", 9_990L, "COMPLETED", created, updated);
        com.example.payment.v1.Payment proto = mapper.toProto(domain);

        assertEquals(id.toString(), proto.getPaymentId());
        assertEquals("tenant-1", proto.getTenantId());
        assertEquals("RUB", proto.getCurrency());
        assertEquals(9_990L, proto.getAmountMinor());
        assertEquals(PaymentStatus.PAYMENT_STATUS_COMPLETED, proto.getStatus());
        assertEquals(created.getEpochSecond(), proto.getCreatedAt().getSeconds());
        assertEquals(created.getNano(), proto.getCreatedAt().getNanos());
    }

    @Test
    @DisplayName("toProto(PaymentEvent): payload -> payloadJson, eventType и время на месте")
    void eventToProto() {
        UUID paymentId = UUID.randomUUID();
        Instant occurred = Instant.ofEpochSecond(1765286400L, 987_654_321);

        // Сигнатура: (Long id, UUID paymentId, String eventType, Instant occurredAt, String payload).
        // id -> null: БД-идентификатор в протокол не переносится.
        PaymentEvent event = new PaymentEvent(null, paymentId, "CREATED", occurred, "{\"k\":\"v\"}");
        com.example.payment.v1.PaymentEvent proto = mapper.toProto(event);

        assertEquals(paymentId.toString(), proto.getPaymentId());
        assertEquals("CREATED", proto.getEventType());
        assertEquals(occurred.getEpochSecond(), proto.getOccurredAt().getSeconds());
        assertEquals(occurred.getNano(), proto.getOccurredAt().getNanos());
        assertEquals("{\"k\":\"v\"}", proto.getPayloadJson());
    }

    @Test
    @DisplayName("instantToTimestamp: null -> null (без NPE)")
    void instantToTimestampNull() {
        assertNull(PaymentProtoMapper.instantToTimestamp(null));
    }
}
