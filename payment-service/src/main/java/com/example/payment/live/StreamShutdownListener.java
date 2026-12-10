package com.example.payment.live;

import lombok.RequiredArgsConstructor;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Graceful shutdown активных стримов: при остановке приложения каждая
 * live-сессия закрывается явным onCompleted - клиент получает корректное
 * завершение потока, а не обрыв соединения (критерий этапа 10).
 */
@Component
@RequiredArgsConstructor
public class StreamShutdownListener {

    private final LiveStatusRegistry registry;

    @EventListener(ContextClosedEvent.class)
    public void onContextClosed() {
        registry.shutdownAll();
    }
}
