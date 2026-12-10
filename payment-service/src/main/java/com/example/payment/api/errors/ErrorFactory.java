package com.example.payment.api.errors;

import com.google.protobuf.Any;
import com.google.rpc.ErrorInfo;
import com.google.rpc.Status;
import io.grpc.Metadata;
import io.grpc.StatusRuntimeException;
import io.grpc.protobuf.ProtoUtils;

/**
 * Превращение бизнес-исключений в gRPC-статусы с богатым ErrorInfo.
 * Код берётся из ErrorReason.grpcCode - единый источник маппинга причина->код.
 * В richStatus код пишется числом grpcCode.value(): ordinal() совпадает с ним
 * только случайно и сломается при перестановке деклараций enum.
 * Ключ для трейлеров берётся от дефолтного инстанса: keyForProto принимает
 * экземпляр сообщения, а не Class.
 */
public final class ErrorFactory {

    private static final Metadata.Key<Status> STATUS_DETAILS_KEY =
            ProtoUtils.keyForProto(Status.getDefaultInstance());

    private ErrorFactory() {
    }

    public static StatusRuntimeException toGrpcError(BusinessException e) {
        ErrorInfo errorInfo = ErrorInfo.newBuilder()
                .setReason(e.getReason().name())
                .putAllMetadata(e.getDetails())
                .build();

        Status richStatus = Status.newBuilder()
                .setCode(e.getReason().grpcCode.value())
                .setMessage(e.getMessage())
                .addDetails(Any.pack(errorInfo))
                .build();

        Metadata trailers = new Metadata();
        trailers.put(STATUS_DETAILS_KEY, richStatus);
        return e.getReason().grpcCode.toStatus()
                .withDescription(e.getMessage())
                .asRuntimeException(trailers);
    }
}
