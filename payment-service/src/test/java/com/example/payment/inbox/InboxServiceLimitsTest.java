package com.example.payment.inbox;

import com.example.payment.api.errors.BusinessException;
import com.example.payment.api.errors.ErrorReason;
import com.example.payment.config.PaymentProps;
import com.example.payment.domain.Payment;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Лимиты inbox и дедупликация по idempotency key (юнит, без контейнеров). */
class InboxServiceLimitsTest {

    private InboxRepository inboxRepo;
    private JdbcTemplate jdbc;
    private InboxService service;

    @BeforeEach
    void setUp() {
        inboxRepo = mock(InboxRepository.class);
        jdbc = mock(JdbcTemplate.class);
        PaymentProps props = new PaymentProps(
                List.of("RUB", "USD"),
                new PaymentProps.Inbox(100, 10, 4, java.time.Duration.ofMillis(200), 5),
                new PaymentProps.Outbox(true, 100, 500, "payment.events"),
                new PaymentProps.Live(256, "payment.live.status"),
                new PaymentProps.Reconcile(300000),
                new PaymentProps.Audit("payment.audit", 1000));
        service = new InboxService(inboxRepo, jdbc, new SimpleMeterRegistry(), props);
        when(inboxRepo.countByStatus(InboxStatus.PENDING)).thenReturn(0L);
        when(inboxRepo.countByTenantIdAndStatus(anyString(), anyString())).thenReturn(0L);
    }

    private static com.example.payment.v1.CreatePaymentRequest request() {
        return com.example.payment.v1.CreatePaymentRequest.newBuilder()
                .setTenantId("t1").setCurrency("RUB").setAmountMinor(100).build();
    }

    @Test
    @DisplayName("нет x-idempotency-key -> IDEMPOTENCY_KEY_REQUIRED")
    void missingKeyRejected() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.accept("t1", " ", request()));
        assertEquals(ErrorReason.IDEMPOTENCY_KEY_REQUIRED, e.getReason());
    }

    @Test
    @DisplayName("глубина очереди исчерпана -> INBOX_OVERFLOW")
    void depthOverflow() {
        when(inboxRepo.countByStatus(InboxStatus.PENDING)).thenReturn(101L);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.accept("t1", "k1", request()));
        assertEquals(ErrorReason.INBOX_OVERFLOW, e.getReason());
    }

    @Test
    @DisplayName("per-tenant cap -> TENANT_CAP_EXCEEDED")
    void tenantCap() {
        when(inboxRepo.countByTenantIdAndStatus("t1", InboxStatus.PENDING)).thenReturn(11L);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.accept("t1", "k1", request()));
        assertEquals(ErrorReason.TENANT_CAP_EXCEEDED, e.getReason());
    }

    @Test
    @DisplayName("валюта вне справочника -> CURRENCY_NOT_SUPPORTED")
    void currencyRejected() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.accept("t1", "k1", request().toBuilder().setCurrency("EUR").build()));
        assertEquals(ErrorReason.CURRENCY_NOT_SUPPORTED, e.getReason());
    }

    @Test
    @DisplayName("первый приём -> ACCEPTED")
    void freshKeyAccepted() {
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        InboxService.AcceptResult result = service.accept("t1", "k1", request());
        assertEquals(InboxService.STATE_ACCEPTED, result.state());
    }

    @Test
    @DisplayName("ретрай после обработки -> DONE с тем же payment_id (критерий этапа 3)")
    void retryReturnsStoredResult() {
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);
        UUID paymentId = UUID.randomUUID();
        Instant now = Instant.now();
        when(inboxRepo.findByRequestId("k1")).thenReturn(Optional.of(
                new InboxEntry("k1", "t1", "{}", InboxStatus.DONE, paymentId, 1, null, now, now)));
        InboxService.AcceptResult result = service.accept("t1", "k1", request());
        assertEquals(InboxService.STATE_DONE, result.state());
        assertEquals(paymentId, result.paymentId());
    }
}
