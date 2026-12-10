package com.example.payment.inbox;

import com.example.payment.api.errors.BusinessException;
import com.example.payment.api.errors.ErrorReason;
import com.example.payment.v1.CreatePaymentRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Критерий этапа 8: лавина 5000 запросов -> сервер жив, избыток отклонён
 * явно (RESOURCE_EXHAUSTED), дублей нет. Kafka не поднимается: outbox
 * отключен, KafkaTemplate ленивый. Требуется Docker (запуск: mvn verify -Pit).
 */
@SpringBootTest
@Testcontainers
class InboxAvalancheIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis =
            new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);

    @org.springframework.test.context.DynamicPropertySource
    static void props(org.springframework.test.context.DynamicPropertyRegistry registry) {
        // Случайный свободный порт: IT не должен воевать за 9090
        // с локальным compose-стендом (BindException: Address already in use)
        registry.add("spring.grpc.server.port", () -> "0");
        registry.add("payment.inbox.max-depth", () -> "200");
        registry.add("payment.inbox.per-tenant-cap", () -> "10");
        registry.add("payment.inbox.poll-interval", () -> "60s");
        registry.add("payment.inbox.worker-pool-size", () -> "1");
        registry.add("payment.outbox.enabled", () -> "false");
    }

    @Autowired
    InboxService inbox;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void avalancheIsShedExplicitlyWithoutDuplicates() throws Exception {
        CreatePaymentRequest req = CreatePaymentRequest.newBuilder()
                .setTenantId("avalanche").setCurrency("RUB").setAmountMinor(100).build();

        ExecutorService pool = Executors.newFixedThreadPool(64);
        AtomicInteger accepted = new AtomicInteger();
        AtomicInteger overflow = new AtomicInteger();
        AtomicInteger capped = new AtomicInteger();

        for (int i = 0; i < 5000; i++) {
            final int idx = i;
            pool.submit(() -> {
                try {
                    inbox.accept("avalanche", "k-" + idx, req);
                    accepted.incrementAndGet();
                } catch (BusinessException e) {
                    if (e.getReason() == ErrorReason.INBOX_OVERFLOW) {
                        overflow.incrementAndGet();
                    } else if (e.getReason() == ErrorReason.TENANT_CAP_EXCEEDED) {
                        capped.incrementAndGet();
                    } else {
                        throw new AssertionError("неожиданная причина: " + e.getReason());
                    }
                }
            });
        }
        pool.shutdown();
        assertTrue(pool.awaitTermination(2, TimeUnit.MINUTES), "нагрузка не завершилась");

        assertEquals(5000, accepted.get() + overflow.get() + capped.get(),
                "каждый запрос получил явный исход");
        assertTrue(overflow.get() + capped.get() > 0, "избыток должен быть отклонён явно");

        // Нет дублей: каждый request_id в inbox уникален
        Long dupInbox = jdbc.queryForObject(
                "SELECT count(*) - count(DISTINCT request_id) FROM payment_inbox", Long.class);
        assertEquals(0L, dupInbox);
        // Нет дублей в платежах
        Long dupPayment = jdbc.queryForObject(
                "SELECT count(*) - count(DISTINCT request_id) FROM payment", Long.class);
        assertEquals(0L, dupPayment);

        // После снятия нагрузки очередь освобождается, новый приём проходит
        jdbc.update("UPDATE payment_inbox SET status = 'DONE' WHERE status = 'PENDING'");
        await().atMost(java.time.Duration.ofSeconds(10))
                .until(() -> inbox.accept("avalanche", "k-after-drain", req)
                        .state().equals(InboxService.STATE_ACCEPTED));
    }
}
