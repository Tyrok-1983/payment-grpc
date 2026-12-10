package com.example.payment.interceptor;

import com.example.payment.config.GrpcContext;
import io.grpc.Context;
import io.grpc.ForwardingServerCallListener.SimpleForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import org.apache.commons.lang3.StringUtils;

/**
 * Вынимает tenant и idempotency-key из metadata и делает их видимыми во всём
 * стеке обработки через io.grpc.Context. Контекст применяется не только к
 * старту вызова, но и к каждому колбэку листенера: unary-обработчики и
 * стриминговые методы вызываются позже, чем startCall, и без обёртки
 * Context.current() в них был бы пуст.
 */
public class MetaContextServerInterceptor implements ServerInterceptor {

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call,
            Metadata headers,
            ServerCallHandler<ReqT, RespT> next) {

        String tenantId = headers.get(GrpcContext.TENANT_HEADER);
        String idempotencyKey = headers.get(GrpcContext.IDEMPOTENCY_HEADER);

        if (StringUtils.isBlank(tenantId)) {
            call.close(Status.INVALID_ARGUMENT.withDescription("missing x-tenant-id header"), headers);
            return new ServerCall.Listener<>() { };
        }

        // withValues принимает минимум две пары ключ/значение — передаём обе
        Context ctx = Context.current().withValues(
                GrpcContext.TENANT, tenantId,
                GrpcContext.IDEMPOTENCY_KEY, idempotencyKey == null ? "" : idempotencyKey);

        // Context.call() объявляет throws Exception - запускаем под try-catch.
        ServerCall.Listener<ReqT> delegate;
        try {
            delegate = ctx.call(() -> next.startCall(call, headers));
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            call.close(Status.INTERNAL.withCause(e).withDescription("listener start failed"), headers);
            return new ServerCall.Listener<>() { };
        }

        return new SimpleForwardingServerCallListener<>(delegate) {
            @Override
            public void onMessage(ReqT message) {
                ctx.run(() -> super.onMessage(message));
            }

            @Override
            public void onHalfClose() {
                ctx.run(super::onHalfClose);
            }

            @Override
            public void onCancel() {
                ctx.run(super::onCancel);
            }

            @Override
            public void onComplete() {
                ctx.run(super::onComplete);
            }
        };
    }
}
