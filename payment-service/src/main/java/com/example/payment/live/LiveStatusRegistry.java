package com.example.payment.live;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Локальный реестр активных live-сессий этой реплики.
 * StreamObserver нельзя сериализовать в Redis - они живут только в памяти
 * процесса; Redis-шина (LiveStatusBus + LiveStatusRelay) отвечает за
 * доставку статуса до нужной реплики, реестр - за финальную милю до клиента.
 * shutdownAll - graceful shutdown: при остановке приложения все сессии
 * закрываются явным onCompleted, клиент не получает обрыв соединения.
 */
@Slf4j
@Component
public class LiveStatusRegistry {

    private final Set<LiveStatusSession> sessions = ConcurrentHashMap.newKeySet();

    /**
     * Регистрирует сессию подписчика.
     *
     * @param session активная сессия
     */
    public void register(LiveStatusSession session) {
        sessions.add(session);
    }

    /**
     * Снимает сессию с регистрации.
     *
     * @param session завершаемая сессия
     */
    public void unregister(LiveStatusSession session) {
        sessions.remove(session);
    }

    /**
     * Доставляет статус всем сессиям указанного тенанта.
     *
     * @param tenantId  тенант (null - всем)
     * @param requestId ключ идемпотентности
     * @param status    статус операции
     * @param paymentId идентификатор платежа
     */
    public void deliver(String tenantId, String requestId, String status, UUID paymentId) {
        sessions.stream()
                .filter(s -> s.matches(tenantId))
                .forEach(s -> s.enqueue(requestId, status, paymentId));
    }

    /**
     * Число активных сессий (для тестов и метрик).
     *
     * @return количество зарегистрированных сессий
     */
    public int size() {
        return sessions.size();
    }

    /**
     * Graceful shutdown: закрывает все активные сессии явным onCompleted.
     */
    public void shutdownAll() {
        log.info("graceful shutdown: closing {} live-status sessions", sessions.size());
        sessions.forEach(LiveStatusSession::stop);
    }
}
