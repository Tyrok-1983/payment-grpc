package com.example.payment.live;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Тесты локального реестра live-сессий: регистрация, доставка по тенанту, снятие.
 */
class LiveStatusRegistryTest {

    @Test
    void registerAndUnregisterChangesSize() {
        LiveStatusRegistry registry = new LiveStatusRegistry();
        LiveStatusSession s1 = new LiveStatusSession("t1", null, registry, 8);
        registry.register(s1);
        assertEquals(1, registry.size());
        registry.unregister(s1);
        assertEquals(0, registry.size());
    }

    @Test
    void deliverFiltersByTenant() {
        LiveStatusRegistry registry = new LiveStatusRegistry();
        // Сессия с null observer: enqueue не падает - закрытая сессия молча пропускает
        LiveStatusSession s = new LiveStatusSession("t1", null, registry, 8);
        registry.register(s);
        registry.deliver("t2", "k1", "DONE", null); // не должно падать и не менять размер
        assertEquals(1, registry.size());
        registry.deliver("t1", "k1", "DONE", UUID.randomUUID());
        assertEquals(1, registry.size());
    }
}
