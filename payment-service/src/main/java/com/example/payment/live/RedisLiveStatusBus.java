package com.example.payment.live;

import com.example.payment.config.PaymentProps;
import com.example.payment.metrics.PaymentMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

/**
 * Redis-реализация шины live-статусов (pub/sub). Сообщение - JSON LiveStatusMessage,
 * Jackson 3 - единый стек JSON с KafkaAuditSink и LiveStatusRelay.
 * Локальный кеш сессий невозможен: StreamObserver не сериализуемы, поэтому
 * кросс-репликовая доставка идёт через Redis-канал, а до локальных сессий
 * сообщение доносит LiveStatusRelay. Redis только для сообщений, не для observer'ов.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisLiveStatusBus implements LiveStatusBus {

    private final StringRedisTemplate redis;
    private final PaymentProps props;
    private final MeterRegistry metrics;
    private final ObjectMapper mapper;

    @Override
    public void publish(String tenantId, String requestId, String status, UUID paymentId) {
        LiveStatusMessage message = new LiveStatusMessage(
                tenantId, requestId, status, paymentId == null ? null : paymentId.toString());
        try {
            redis.convertAndSend(props.live().redisChannel(), mapper.writeValueAsString(message));
        } catch (Exception e) {
            // Шина не должна ломать основной поток обработки платежа
            metrics.counter(PaymentMetrics.LIVE_PUBLISH_FAILED).increment();
            log.warn("live-status publish failed: {}", e.getMessage());
        }
    }
}
