package com.example.payment.config;

import com.example.payment.live.LiveStatusRelay;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * Конфигурация Redis: подписка релея live-статусов на канал pub/sub.
 */
@Configuration
@RequiredArgsConstructor
public class RedisConfig {

    private final LiveStatusRelay relay;

    /**
     * Контейнер слушателей Redis с подпиской на канал live-статусов.
     *
     * @param factory фабрика соединений Redis
     * @param props   конфигурация сервиса
     * @return контейнер с подпиской релея
     */
    @Bean
    RedisMessageListenerContainer liveStatusListenerContainer(
            RedisConnectionFactory factory, PaymentProps props) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.addMessageListener(relay, new ChannelTopic(props.live().redisChannel()));
        return container;
    }
}
