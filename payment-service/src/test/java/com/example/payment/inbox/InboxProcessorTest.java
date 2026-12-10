package com.example.payment.inbox;

import com.example.payment.audit.AuditPublisher;
import com.example.payment.config.PaymentProps;
import com.example.payment.domain.OutboxRepository;
import com.example.payment.domain.PaymentEventRepository;
import com.example.payment.domain.PaymentRepository;
import com.example.payment.live.LiveStatusBus;
import com.example.payment.v1.CreatePaymentRequest;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Юнит-тесты воркера inbox: успешная обработка создаёт платёж + события + outbox
 * и закрывает запись; ядовитый payload уходит в ретрай или FAILED по числу попыток;
 * afterCommit доносит исход наружу (bus + аудит) - это отдельный шаг после commit.
 */
class InboxProcessorTest {

    private TransactionTemplate tx;
    private JdbcTemplate jdbc;
    private InboxRepository inboxRepo;
    private PaymentRepository payments;
    private PaymentEventRepository events;
    private OutboxRepository outboxRepo;
    private LiveStatusBus bus;
    private AuditPublisher audit;
    private InboxProcessor processor;

    @BeforeEach
    void setUp() {
        tx = mock(TransactionTemplate.class);
        jdbc = mock(JdbcTemplate.class);
        inboxRepo = mock(InboxRepository.class);
        payments = mock(PaymentRepository.class);
        events = mock(PaymentEventRepository.class);
        outboxRepo = mock(OutboxRepository.class);
        bus = mock(LiveStatusBus.class);
        audit = mock(AuditPublisher.class);
        PaymentProps props = new PaymentProps(
                List.of("RUB", "USD"),
                new PaymentProps.Inbox(10, 2, 1, Duration.ofMillis(10), 3),
                new PaymentProps.Outbox(true, 10, 500, "t"),
                new PaymentProps.Live(8, "ch"),
                new PaymentProps.Reconcile(1),
                new PaymentProps.Audit("audit", 100));
        processor = new InboxProcessor(tx, jdbc, inboxRepo, payments, events,
                outboxRepo, props, bus, audit, new SimpleMeterRegistry());

        // TransactionTemplate.execute запускает переданный колбэк без транзакции
        when(tx.execute(any())).thenAnswer(inv ->
                ((TransactionCallback<?>) inv.getArgument(0)).doInTransaction(null));
    }

    private InboxEntry entry(String payload, int attempts) {
        return new InboxEntry("k1", "t1", payload, InboxStatus.PENDING, null,
                attempts, null, java.time.Instant.now(), java.time.Instant.now());
    }

    private CreatePaymentRequest rubRequest() {
        return CreatePaymentRequest.newBuilder()
                .setTenantId("t1").setCurrency("RUB").setAmountMinor(100).build();
    }

    @Test
    void successCreatesPaymentEventsOutboxAndCompletesEntry() {
        when(jdbc.query(anyString(), any(RowMapper.class), any())).thenReturn(List.of("k1"));
        when(inboxRepo.findById("k1")).thenReturn(java.util.Optional.of(entry(
                InboxService.toJson(rubRequest()), 0)));

        InboxProcessor.Outcome outcome = processor.processOne();

        assertEquals("COMPLETED", outcome.status());
        assertEquals("t1", outcome.tenantId());
        verify(payments).save(any(com.example.payment.domain.Payment.class));
        verify(events, times(2)).save(any(com.example.payment.domain.PaymentEvent.class));
        verify(outboxRepo).save(any(com.example.payment.domain.OutboxEntry.class));
        verify(inboxRepo).complete(eq("k1"), eq(InboxStatus.DONE), eq(outcome.paymentId()), any());
        // bus.publish здесь НЕ вызывается: публикация - шаг после commit
        verify(bus, never()).publish(anyString(), anyString(), anyString(), any());
    }

    @Test
    void afterCommitDeliversOutcomeToBusAndAudit() {
        UUID paymentId = UUID.randomUUID();
        InboxProcessor.Outcome outcome =
                new InboxProcessor.Outcome("t1", "k1", "COMPLETED", paymentId);

        processor.afterCommit(outcome);

        verify(bus).publish("t1", "k1", "COMPLETED", paymentId);
        verify(audit).publish(any(com.example.payment.audit.AuditEvent.class));
    }

    @Test
    void emptyQueueReturnsNull() {
        when(jdbc.query(anyString(), any(RowMapper.class), any())).thenReturn(List.of());
        assertNull(processor.processOne());
    }

    @Test
    void poisonPayloadRetriesUntilAttemptsExhausted() {
        when(jdbc.query(anyString(), any(RowMapper.class), any())).thenReturn(List.of("k1"));
        when(inboxRepo.findById("k1"))
                .thenReturn(java.util.Optional.of(entry("not a json", 0)))
                .thenReturn(java.util.Optional.of(entry("not a json", 2)));

        InboxProcessor.Outcome first = processor.processOne();
        assertEquals(InboxStatus.FAILED, first.status());
        verify(inboxRepo).recordFailure(eq("k1"), eq(InboxStatus.PENDING), anyString(), any(), any());

        InboxProcessor.Outcome last = processor.processOne();
        assertEquals(InboxStatus.FAILED, last.status());
        verify(inboxRepo).recordFailure(eq("k1"), eq(InboxStatus.FAILED), anyString(), any(), any());
        verify(payments, never()).save(any(com.example.payment.domain.Payment.class));
    }

    @Test
    void unsupportedCurrencyFailsEntry() {
        when(jdbc.query(anyString(), any(RowMapper.class), any())).thenReturn(List.of("k1"));
        CreatePaymentRequest gbp = CreatePaymentRequest.newBuilder()
                .setTenantId("t1").setCurrency("GBP").setAmountMinor(1).build();
        when(inboxRepo.findById("k1"))
                .thenReturn(java.util.Optional.of(entry(InboxService.toJson(gbp), 0)));

        InboxProcessor.Outcome outcome = processor.processOne();

        assertEquals(InboxStatus.FAILED, outcome.status());
        verify(inboxRepo).recordFailure(eq("k1"), eq(InboxStatus.PENDING),
                contains("unsupported currency"), any(), any());
    }
}
