package com.example.payment.audit;

import java.time.Instant;

/**
 * Событие аудита: что, кто и с каким исходом произошло в системе.
 */
public record AuditEvent(Instant ts, String tenantId, String action, String requestId, String outcome) {
}
