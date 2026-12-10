package com.example.payment.api.mapper;

import com.example.payment.domain.Payment;
import com.example.payment.domain.PaymentEvent;
import com.example.payment.v1.PaymentStatus;
import com.google.protobuf.Timestamp;
import org.mapstruct.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Преобразование доменной модели в протокольную (payment.v1).
 * Реализация генерируется MapStruct на этапе компиляции: protobuf-билдеры
 * распознаются автоматически (newBuilder/build), record-аксессоры — как источники.
 * componentModel = SPRING позволяет инжектить маппер через конструктор.
 * Маппинг строки в PaymentStatus - единственная точка истины: и ответ API,
 * и live-статусы (LiveStatusSession) используют один метод.
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING,
        nullValueCheckStrategy = NullValueCheckStrategy.ALWAYS,
        unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface PaymentProtoMapper {

    /** UUID -> String явно: конверсия по умолчанию превращает null в строку "null". */
    @Mapping(target = "paymentId", qualifiedByName = "uuidToString")
    @Mapping(target = "status", qualifiedByName = "paymentStatus")
    @Mapping(target = "createdAt", qualifiedByName = "instantToTimestamp")
    com.example.payment.v1.Payment toProto(Payment payment);

    @Mapping(target = "payloadJson", source = "payload")
    @Mapping(target = "occurredAt", qualifiedByName = "instantToTimestamp")
    com.example.payment.v1.PaymentEvent toProto(PaymentEvent event);

    /**
     * Строковый статус БД -> протокольный enum.
     * Null-safe: null не дойдёт до switch, а вернёт UNSPECIFIED по умолчанию.
     * DONE - терминальный статус inbox (результат готов): live-статусы и ответы
     * приёма сообщают его как COMPLETED.
     */
    @Named("paymentStatus")
    static PaymentStatus paymentStatus(String s) {
        if (s == null) {
            return PaymentStatus.PAYMENT_STATUS_UNSPECIFIED;
        }
        return switch (s) {
            case "COMPLETED", "DONE" -> PaymentStatus.PAYMENT_STATUS_COMPLETED;
            case "FAILED" -> PaymentStatus.PAYMENT_STATUS_FAILED;
            case "PENDING" -> PaymentStatus.PAYMENT_STATUS_PENDING;
            default -> PaymentStatus.PAYMENT_STATUS_UNSPECIFIED;
        };
    }

    /**
     * Instant -> protobuf Timestamp с сохранением наносекунд.
     * Timestamps.fromMillis огрубил бы время до миллисекунд, поэтому ручной билдер — канон.
     */
    @Named("instantToTimestamp")
    static Timestamp instantToTimestamp(Instant i) {
        if (i == null) {
            return null;
        }
        return Timestamp.newBuilder()
                .setSeconds(i.getEpochSecond())
                .setNanos(i.getNano())
                .build();
    }

    /** UUID -> String; null остаётся null. */
    @Named("uuidToString")
    static String uuidToString(UUID id) {
        return id == null ? null : id.toString();
    }
}
