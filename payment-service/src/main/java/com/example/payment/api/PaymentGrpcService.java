package com.example.payment.api;

import com.example.payment.api.errors.BusinessException;
import com.example.payment.api.errors.ErrorReason;
import com.example.payment.api.mapper.PaymentProtoMapper;
import com.example.payment.config.GrpcContext;
import com.example.payment.config.PaymentProps;
import com.example.payment.domain.Payment;
import com.example.payment.domain.PaymentEvent;
import com.example.payment.domain.PaymentEventRepository;
import com.example.payment.domain.PaymentRepository;
import com.example.payment.inbox.InboxService;
import com.example.payment.interceptor.GrpcExceptionInterceptor;
import com.example.payment.interceptor.MetaContextServerInterceptor;
import com.example.payment.interceptor.ProtovalidateServerInterceptor;
import com.example.payment.live.LiveStatusRegistry;
import com.example.payment.live.LiveStatusSession;
import com.example.payment.v1.CreatePaymentRequest;
import com.example.payment.v1.CreatePaymentResponse;
import com.example.payment.v1.GetPaymentRequest;
import com.example.payment.v1.ListPaymentEventsRequest;
import com.example.payment.v1.LiveStatusCommand;
import com.example.payment.v1.OperationStatus;
import com.example.payment.v1.PaymentServiceGrpc;
import com.example.payment.v1.PaymentStatus;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.grpc.server.service.GrpcService;

import java.util.Objects;
import java.util.UUID;

/**
 * Реализация контракта payment.v1.PaymentService.
 * CreatePayment идемпотентен (durable inbox), GetPayment - чтение,
 * ListPaymentEvents - server streaming с учётом отмены клиента,
 * LiveStatus - bidi-канал статусов с Redis-доставкой между репликами.
 *
 * Интерцепторы навешаны на сам сервис (версия-независимая регистрация):
 * в gRPC первый в списке - внешний. Порядок: meta (поднимает контекст
 * тенанта для всех ниже) -> protovalidate (отсеивает невалидные запросы,
 * не доходя до бизнес-логики) -> exceptions (обёрнут вокруг сервиса,
 * ловит его исключения последним).
 *
 * Импорт Payment - только доменный (com.example.payment.domain.Payment),
 * протокольный тип в сигнатурах пишется полностью как com.example.payment.v1.Payment.
 */
@GrpcService(interceptors = {
        MetaContextServerInterceptor.class,
        ProtovalidateServerInterceptor.class,
        GrpcExceptionInterceptor.class})
@RequiredArgsConstructor
public class PaymentGrpcService extends PaymentServiceGrpc.PaymentServiceImplBase {

    private final InboxService inbox;
    private final PaymentRepository payments;
    private final PaymentEventRepository events;
    private final LiveStatusRegistry registry;
    private final PaymentProps props;
    private final PaymentProtoMapper mapper;

    @Override
    public void createPayment(CreatePaymentRequest request, StreamObserver<CreatePaymentResponse> response) {
        var accepted = inbox.accept(
                StringUtils.defaultIfBlank(GrpcContext.TENANT.get(), request.getTenantId()),
                GrpcContext.IDEMPOTENCY_KEY.get(),
                request);
        response.onNext(CreatePaymentResponse.newBuilder()
                .setRequestId(accepted.requestId())
                .setStatus(InboxService.STATE_DONE.equals(accepted.state())
                        ? PaymentStatus.PAYMENT_STATUS_COMPLETED
                        : PaymentStatus.PAYMENT_STATUS_PENDING)
                .setPaymentId(Objects.toString(accepted.paymentId(), ""))
                .build());
        response.onCompleted();
    }

    @Override
    public void getPayment(GetPaymentRequest request,
                           StreamObserver<com.example.payment.v1.Payment> response) {
        Payment p = payments.findById(parseId(request.getPaymentId()))
                .orElseThrow(() -> BusinessException.of(ErrorReason.PAYMENT_NOT_FOUND,
                        "payment not found: " + request.getPaymentId()));
        response.onNext(mapper.toProto(p));
        response.onCompleted();
    }

    @Override
    public void listPaymentEvents(ListPaymentEventsRequest request,
                                  StreamObserver<com.example.payment.v1.PaymentEvent> response) {
        ServerCallStreamObserver<com.example.payment.v1.PaymentEvent> so =
                (ServerCallStreamObserver<com.example.payment.v1.PaymentEvent>) response;

        // Backpressure через onReady: обработчик срабатывает при переходе потока
        // в готовность и будит ожидающий монитором цикл - busy-wait с Thread.sleep(5)
        // на gRPC-потоке не нужен. Монитор-объект локален для вызова: стримы
        // независимы, notify из одного не будит чужие.
        Object readiness = new Object();
        so.setOnReadyHandler(() -> {
            synchronized (readiness) {
                readiness.notifyAll();
            }
        });

        for (PaymentEvent e : events.findByPaymentIdOrderByOccurredAtAsc(parseId(request.getPaymentId()))) {
            if (so.isCancelled()) {
                return; // отмена клиента корректно закрывает поток
            }
            if (!awaitReady(so, readiness)) {
                // Прерывание или отмена: onNext на неготовом observer бросил бы
                // IllegalStateException - поток корректно завершается без отправки.
                return;
            }
            so.onNext(mapper.toProto(e));
        }
        so.onCompleted();
    }

    @Override
    public StreamObserver<LiveStatusCommand> liveStatus(StreamObserver<OperationStatus> response) {
        ServerCallStreamObserver<OperationStatus> so =
                (ServerCallStreamObserver<OperationStatus>) response;
        LiveStatusSession session = new LiveStatusSession(
                GrpcContext.TENANT.get(), so, registry, props.live().sessionBuffer());
        session.start();
        return new StreamObserver<>() {
            @Override
            public void onNext(LiveStatusCommand cmd) {
                if (cmd.getType() == LiveStatusCommand.Type.TYPE_UNSUBSCRIBE) {
                    session.stop();
                }
            }

            @Override
            public void onError(Throwable t) {
                session.stop();
            }

            @Override
            public void onCompleted() {
                session.stop();
            }
        };
    }

    private static UUID parseId(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            throw BusinessException.of(ErrorReason.VALIDATION_FAILED, "payment_id must be a UUID");
        }
    }

    /**
     * Ожидает готовности потока к отправке. Рабочий сценарий - уведомление от
     * onReadyHandler; wait(100) - страховка от потерянного notify на случай,
     * если переход в готовность и проверка разошлись. Прерывание и отмена
     * дают false: вызывающий код завершает поток без onNext.
     *
     * @param so        стриминговый observer
     * @param readiness монитор, на который стучит onReadyHandler
     * @return true, если поток готов и отправка безопасна
     */
    private static boolean awaitReady(ServerCallStreamObserver<?> so, Object readiness) {
        if (so.isCancelled()) {
            return false;
        }
        if (so.isReady()) {
            return true;
        }
        synchronized (readiness) {
            while (!so.isCancelled() && !so.isReady()) {
                try {
                    readiness.wait(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return so.isReady();
    }
}
