package com.example.payment.live;

import com.example.payment.config.PaymentProps;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

/**
 * Приёмник Redis pub/sub: доносит JSON-сообщение шины до локальных live-сессий.
 * Jackson 3 (tools.jackson) - единый стек JSON с KafkaAuditSink и автоконфигурацией
 * Boot 4; records сериализуются нативно, ручная конфигурация не нужна.
 * Битые сообщения пропускаются с warning - одна кривая публикация не роняет
 * контейнер слушателей и не выбивает остальные подписки.
 */
@Slf4j
@Component
public class LiveStatusRelay implements MessageListener {

    private final LiveStatusRegistry registry;
    private final PaymentProps props;
    private final ObjectMapper mapper;

    /**
     * Создаёт релей с реестром сессий и конфигурацией.
     *
     * @param registry локальный реестр сессий
     * @param props    конфигурация сервиса
     * @param mapper   автоконфигурированный Jackson 3 ObjectMapper
     */
    public LiveStatusRelay(LiveStatusRegistry registry, PaymentProps props, ObjectMapper mapper) {
        this.registry = registry;
        this.props = props;
        this.mapper = mapper;
    }

    /**
     * Имя канала подписки из конфигурации.
     *
     * @return Redis-канал live-статусов
     */
    public String channel() {
        return props.live().redisChannel();
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            LiveStatusMessage msg = mapper.readValue(message.getBody(), LiveStatusMessage.class);
            UUID paymentId = StringUtils.isEmpty(msg.paymentId())
                    ? null : UUID.fromString(msg.paymentId());
            registry.deliver(msg.tenantId(), msg.requestId(), msg.status(), paymentId);
        } catch (Exception e) {
            log.warn("live-status relay error: {}", e.getMessage());
        }
    }
}
