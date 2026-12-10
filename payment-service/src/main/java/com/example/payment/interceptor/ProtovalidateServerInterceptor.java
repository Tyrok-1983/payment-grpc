package com.example.payment.interceptor;

import build.buf.protovalidate.Validator;
import build.buf.protovalidate.ValidatorFactory;
import build.buf.protovalidate.exceptions.ValidationException;
import io.grpc.ForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;

/**
 * Валидация входящих сообщений по buf.validate-аннотациям proto-схемы.
 * Нарушение контракта закрывает вызов INVALID_ARGUMENT — запрос не доходит
 * до бизнес-логики, схема остаётся единственным источником правил.
 */
public class ProtovalidateServerInterceptor implements ServerInterceptor {

    private final Validator validator = ValidatorFactory.newBuilder().build();

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call,
            Metadata headers,
            ServerCallHandler<ReqT, RespT> next) {
        return new ForwardingServerCallListener.SimpleForwardingServerCallListener<ReqT>(
                next.startCall(call, headers)) {
            @Override
            public void onMessage(ReqT message) {
                try {
                    validator.validate((com.google.protobuf.Message) message);
                } catch (ValidationException e) {
                    call.close(Status.INVALID_ARGUMENT
                            .withDescription("validation failed: " + e.getMessage()), new Metadata());
                    return;
                }
                super.onMessage(message);
            }
        };
    }
}
