package com.example.payment.inbox;

import com.example.payment.api.errors.BusinessException;
import com.example.payment.api.errors.ErrorReason;
import com.example.payment.config.PaymentProps;
import com.example.payment.v1.CreatePaymentRequest;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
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

/**
 * Юнит-тесты приёма операций в inbox: лимиты, дедуп, JSON round-trip.
 * Статусы и состояния приёма берутся из InboxStatus/InboxService:
 * литеральные строки в тестах маскировали бы рассинхрон с прод-кодом.
 */
class InboxServiceTest {

    private InboxRepository inboxRepo;
    private JdbcTemplate jdbc;
    private InboxService service;
    private PaymentProps props;

    @BeforeEach
    void setUp() {
        inboxRepo = mock(InboxRepository.class);
        jdbc = mock(JdbcTemplate.class);
        props = new PaymentProps(
                List.of("RUB", "USD"),
                new PaymentProps.Inbox(10, 2, 1, Duration.ofMillis(10), 3),
                new PaymentProps.Outbox(true, 10, 500, "t"),
                new PaymentProps.Live(8, "ch"),
                new PaymentProps.Reconcile(1),
                new PaymentProps.Audit("audit", 100));
        service = new InboxService(inboxRepo, jdbc, new SimpleMeterRegistry(), props);
    }

    private CreatePaymentRequest request(String currency) {
        return CreatePaymentRequest.newBuilder()
                .setTenantId("t1").setCurrency(currency).setAmountMinor(100).build();
    }

    @Test
    void blankIdempotencyKeyRejected() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.accept("t1", "  ", request("RUB")));
        assertEquals(ErrorReason.IDEMPOTENCY_KEY_REQUIRED, e.getReason());
    }

    @Test
    void overflowRejectedWhenDepthExceeded() {
        when(inboxRepo.countByStatus(InboxStatus.PENDING)).thenReturn(10L);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.accept("t1", "k1", request("RUB")));
        assertEquals(ErrorReason.INBOX_OVERFLOW, e.getReason());
    }

    @Test
    void tenantCapRejected() {
        when(inboxRepo.countByStatus(InboxStatus.PENDING)).thenReturn(1L);
        when(inboxRepo.countByTenantIdAndStatus("t1", InboxStatus.PENDING)).thenReturn(2L);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.accept("t1", "k1", request("RUB")));
        assertEquals(ErrorReason.TENANT_CAP_EXCEEDED, e.getReason());
    }

    @Test
    void unsupportedCurrencyRejected() {
        when(inboxRepo.countByStatus(InboxStatus.PENDING)).thenReturn(0L);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.accept("t1", "k1", request("GBP")));
        assertEquals(ErrorReason.CURRENCY_NOT_SUPPORTED, e.getReason());
    }

    @Test
    void freshKeyAccepted() {
        when(inboxRepo.countByStatus(InboxStatus.PENDING)).thenReturn(0L);
        when(inboxRepo.countByTenantIdAndStatus(anyString(), anyString())).thenReturn(0L);
        when(jdbc.update(anyString(), any(), any(), any(), any(), any())).thenReturn(1);
        InboxService.AcceptResult r = service.accept("t1", "k1", request("RUB"));
        assertEquals(InboxService.STATE_ACCEPTED, r.state());
    }

    @Test
    void retryWithSameKeyReturnsDoneResult() {
        when(inboxRepo.countByStatus(InboxStatus.PENDING)).thenReturn(0L);
        when(inboxRepo.countByTenantIdAndStatus(anyString(), anyString())).thenReturn(0L);
        when(jdbc.update(anyString(), any(), any(), any(), any(), any())).thenReturn(0);
        UUID paymentId = UUID.randomUUID();
        when(inboxRepo.findByRequestId("k1")).thenReturn(Optional.of(new InboxEntry(
                "k1", "t1", "{}", InboxStatus.DONE, paymentId, 1, null, Instant.now(), Instant.now())));
        InboxService.AcceptResult r = service.accept("t1", "k1", request("RUB"));
        assertEquals(InboxService.STATE_DONE, r.state());
        assertEquals(paymentId, r.paymentId());
    }

    @Test
    void retryWhilePendingStaysAccepted() {
        when(inboxRepo.countByStatus(InboxStatus.PENDING)).thenReturn(0L);
        when(inboxRepo.countByTenantIdAndStatus(anyString(), anyString())).thenReturn(0L);
        when(jdbc.update(anyString(), any(), any(), any(), any(), any()))
                .thenThrow(new DataIntegrityViolationException("dup"));
        when(inboxRepo.findByRequestId("k1")).thenReturn(Optional.of(new InboxEntry(
                "k1", "t1", "{}", InboxStatus.PENDING, null, 1, null, Instant.now(), Instant.now())));
        InboxService.AcceptResult r = service.accept("t1", "k1", request("RUB"));
        assertEquals(InboxService.STATE_ACCEPTED, r.state());
    }

    @Test
    void jsonRoundTripPreservesFields() {
        CreatePaymentRequest req = CreatePaymentRequest.newBuilder()
                .setTenantId("t1").setCurrency("RUB").setAmountMinor(42_500)
                .setDescription("demo").setCorrelationId("corr-1").build();
        CreatePaymentRequest back = InboxService.fromJson(InboxService.toJson(req));
        assertEquals(req, back);
    }
}
