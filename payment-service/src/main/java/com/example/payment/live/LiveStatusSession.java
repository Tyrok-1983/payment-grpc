package com.example.payment.live;

import com.example.payment.api.mapper.PaymentProtoMapper;
import com.example.payment.config.PaymentProps;
import com.example.payment.v1.OperationStatus;
import com.google.protobuf.Timestamp;
import io.grpc.Status;
import io.grpc.stub.ServerCallStreamObserver;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static java.util.concurrent.TimeUnit.MILLISECONDS;

/**
 * Одна активная live-сессия подписчика (bidi-стрим).
 *
 * Контракт этапа 4: буфер ограничен по числу «неотправленных» сообщений
 * (в очереди плюс уже взятые pump-потоком). Если продюсер не помещает
 * сообщение в буфер - сессия закрывается явным onError(RESOURCE_EXHAUSTED)
 * и снимается с регистрации. Клиент после RESOURCE_EXHAUSTED обязан
 * переподписаться - осознанная семантика сброса медленного подписчика.
 * Отмена клиента тоже снимает сессию.
 */
@Slf4j
public final class LiveStatusSession {

    /** Окно микробатчинга: соседние события уходят клиенту одной пачкой. */
    private static final Duration BATCH_WINDOW = Duration.ofMillis(25);
    /** Как часто pump просыпается проверить отмену, когда буфер пуст. */
    private static final Duration IDLE_POLL = Duration.ofMillis(100);
    /** Пауза, пока клиент не готов читать (backpressure). */
    private static final Duration READINESS_BACKOFF = Duration.ofMillis(20);

    private final String tenantId;
    private final ServerCallStreamObserver<OperationStatus> observer;
    private final LiveStatusRegistry registry;
    private final int capacity;

    private final LinkedBlockingQueue<OperationStatus> buffer = new LinkedBlockingQueue<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    /** Принятые от продюсера, но ещё не отправленные клиенту сообщения. */
    private final AtomicInteger unsent = new AtomicInteger();
    private final Thread pumpThread;

    public LiveStatusSession(String tenantId,
                             ServerCallStreamObserver<OperationStatus> observer,
                             LiveStatusRegistry registry,
                             int bufferCapacity) {
        this.tenantId = tenantId;
        this.observer = observer;
        this.registry = registry;
        this.capacity = Math.max(1, bufferCapacity);
        this.pumpThread = Thread.ofVirtual().name("live-status-" + tenantId).unstarted(this::pump);
        if (observer != null) {
            observer.setOnCancelHandler(this::stop);
        }
    }

    /** Регистрирует сессию в реестре и запускает pump-поток. */
    public void start() {
        registry.register(this);
        pumpThread.start();
    }

    /**
     * Кладёт сообщение в буфер. Считает ёмкость атомарно: резерв слота
     * и запись в буфер разделены, поэтому переполнение детерминировано.
     *
     * @return true, если сообщение принято
     */
    public boolean enqueue(String requestId, String status, UUID paymentId) {
        if (closed.get()) {
            return false;
        }
        OperationStatus message = buildMessage(requestId, status, paymentId);
        boolean reserved = unsent.updateAndGet(n -> n < capacity ? n + 1 : n) < capacity;
        if (!reserved) {
            overflow(message);
            return false;
        }
        buffer.offer(message);
        return true;
    }

    /** Переполнение буфера: явное RESOURCE_EXHAUSTED, снятие с регистрации. */
    private void overflow(OperationStatus dropped) {
        if (closed.compareAndSet(false, true)) {
            log.warn("live session overflow, tenant={}, dropping message {}",
                    tenantId, dropped.getRequestId());
            registry.unregister(this);
            if (observer != null) {
                observer.onError(Status.RESOURCE_EXHAUSTED
                        .withDescription("live status buffer overflow (tenant " + tenantId + ")")
                        .asRuntimeException());
            }
            pumpThread.interrupt();
        }
    }

    /** Закрывает сессию: снятие с регистрации и явный onCompleted клиенту. */
    public void stop() {
        if (closed.compareAndSet(false, true)) {
            registry.unregister(this);
            if (observer != null) {
                observer.onCompleted();
            }
            pumpThread.interrupt();
        }
    }

    public boolean matches(String tenant) {
        return tenant == null || tenant.equals(tenantId);
    }

    public String tenantId() {
        return tenantId;
    }

    /** Число сообщений в буфере (для метрик). */
    public int queued() {
        return buffer.size();
    }

    private void pump() {
        try {
            while (!closed.get()) {
                OperationStatus first = buffer.poll(IDLE_POLL.toMillis(), MILLISECONDS);
                if (first == null) {
                    continue;
                }
                sleep(BATCH_WINDOW);
                send(first);
                OperationStatus next;
                while (!closed.get() && (next = buffer.poll()) != null) {
                    send(next);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void send(OperationStatus message) {
        try {
            if (observer == null) {
                return;
            }
            if (observer.isCancelled()) {
                stop();
                return;
            }
            while (!closed.get() && !observer.isReady()) {
                sleep(READINESS_BACKOFF);
            }
            if (!closed.get()) {
                observer.onNext(message);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            log.warn("live session send failed: {}", e.getMessage());
            if (closed.compareAndSet(false, true)) {
                registry.unregister(this);
            }
        } finally {
            unsent.decrementAndGet();
        }
    }

    private static void sleep(Duration duration) throws InterruptedException {
        TimeUnit.MILLISECONDS.sleep(duration.toMillis());
    }

    private OperationStatus buildMessage(String requestId, String status, UUID paymentId) {
        Instant now = Instant.now();
        var builder = OperationStatus.newBuilder()
                .setRequestId(requestId)
                // Единая точка маппинга строки в PaymentStatus - PaymentProtoMapper:
                // здесь и в ответах API маппинг не может разъехаться.
                .setStatus(PaymentProtoMapper.paymentStatus(status))
                .setUpdatedAt(Timestamp.newBuilder()
                        .setSeconds(now.getEpochSecond())
                        .setNanos(now.getNano()));
        if (paymentId != null) {
            builder.setPaymentId(paymentId.toString());
        }
        return builder.build();
    }
}
