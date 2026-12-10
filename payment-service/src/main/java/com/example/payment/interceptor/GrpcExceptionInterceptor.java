package com.example.payment.interceptor;

import com.example.payment.api.errors.BusinessException;
import com.example.payment.api.errors.ErrorFactory;
import io.grpc.ForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import lombok.extern.slf4j.Slf4j;

/**
 * Преобразование исключений сервисного слоя в gRPC-статусы.
 * Бизнес-исключения -> ErrorFactory (с ErrorInfo-деталями в трейлерах),
 * уже готовые StatusRuntimeException -> как есть,
 * остальное -> INTERNAL без утечки деталей наружу.
 */
@Slf4j
public class GrpcExceptionInterceptor implements ServerInterceptor {

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call,
            Metadata headers,
            ServerCallHandler<ReqT, RespT> next) {
        return new ForwardingServerCallListener.SimpleForwardingServerCallListener<ReqT>(
                next.startCall(call, headers)) {
            @Override
            public void onHalfClose() {
                try {
                    super.onHalfClose();
                } catch (StatusRuntimeException e) {
                    // Уже готовый статус (например, из ProtovalidateServerInterceptor) —
                    // передаём без изменений, чтобы не затирать код и детали.
                    log.debug("grpc status passthrough: {}", e.getStatus().getCode());
                    close(e.getStatus(), e.getTrailers());
                } catch (BusinessException e) {
                    log.warn("business error: {}", e.getReason(), e);
                    StatusRuntimeException rich = ErrorFactory.toGrpcError(e);
                    close(rich.getStatus(), rich.getTrailers());
                } catch (Exception e) {
                    log.error("unexpected error", e);
                    close(Status.INTERNAL.withDescription("internal error"), new Metadata());
                }
            }

            private void close(Status status, Metadata trailers) {
                if (call.isCancelled()) {
                    return; // клиент уже ушёл — close запрещён, иначе IllegalStateException
                }
                call.close(status, trailers);
            }
        };
    }
}
