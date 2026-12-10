package com.example.payment.api.errors;

import lombok.Getter;

import java.util.Map;

/**
 * Бизнес-исключение: типизированная причина + детали для google.rpc.ErrorInfo.
 * Причина и детали не теряются между выбросом и обработкой: ErrorFactory
 * кладёт их в трейлеры вызова, чтобы клиент получил машиночитаемую ошибку.
 */
@Getter
public class BusinessException extends RuntimeException {

    private final ErrorReason reason;
    private final Map<String, String> details;

    public BusinessException(ErrorReason reason, Map<String, String> details, Throwable cause) {
        super(details == null || details.isEmpty()
                ? reason.name()
                : reason.name() + ": " + details, cause);
        this.reason = reason;
        this.details = details == null ? Map.of() : Map.copyOf(details);
    }

    /** Простая форма: одна текстовая деталь. */
    public static BusinessException of(ErrorReason reason, String detail) {
        return new BusinessException(reason, Map.of("detail", detail), null);
    }

    /** Простая форма с первопричиной. */
    public static BusinessException of(ErrorReason reason, String detail, Throwable cause) {
        return new BusinessException(reason, Map.of("detail", detail), cause);
    }

    /** Форма с деталями для ErrorInfo.metadata (например, currency, max_depth, cap). */
    public static BusinessException of(ErrorReason reason, String detail, Map<String, String> extraDetails) {
        var merged = new java.util.LinkedHashMap<String, String>();
        if (detail != null && !detail.isBlank()) {
            merged.put("detail", detail);
        }
        if (extraDetails != null) {
            merged.putAll(extraDetails);
        }
        return new BusinessException(reason, merged, null);
    }
}
