package com.example.payment.outbox;

import com.example.payment.config.PaymentProps;
import com.example.payment.domain.OutboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * Релей outbox: публикует неопубликованные записи в Kafka и отмечает их.
 * Между публикацией и отметкой возможен дубль при падении - consumer
 * обязан быть идемпотентным (зафиксировано в README).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRelay {

    private final OutboxRepository outboxRepo;
    private final KafkaTemplate<String, String> kafka;
    private final PaymentProps props;

    /**
     * Очередной такт релея: партия неопубликованных записей в Kafka.
     */
    @Scheduled(fixedDelayString = "${payment.outbox.relay-interval-ms:500}")
    public void relay() {
        if (!props.outbox().enabled()) {
            return;
        }
        for (var entry : outboxRepo.findTop100ByPublishedFalseOrderByIdAsc()) {
            try {
                kafka.send(props.outbox().topic(), entry.paymentId().toString(), entry.payload())
                        .get(2, TimeUnit.SECONDS);
                outboxRepo.markPublished(entry.id());
            } catch (Exception e) {
                log.warn("outbox relay retry later: {}", e.getMessage());
                return; // неразмеченные строки уйдут на следующем тике
            }
        }
    }
}
