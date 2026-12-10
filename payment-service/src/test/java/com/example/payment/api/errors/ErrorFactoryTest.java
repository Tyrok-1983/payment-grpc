package com.example.payment.api.errors;

import com.google.rpc.ErrorInfo;
import io.grpc.Metadata;
import io.grpc.Status.Code;
import io.grpc.StatusRuntimeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Тесты ErrorFactory: код статуса берётся из ErrorReason.grpcCode,
 * ErrorInfo с reason и деталями кладётся в трейлеры.
 */
class ErrorFactoryTest {

    @ParameterizedTest
    @EnumSource(ErrorReason.class)
    @DisplayName("каждая причина маппится ровно в свой grpcCode")
    void codeMatchesReasonEnum(ErrorReason reason) {
        StatusRuntimeException e = ErrorFactory.toGrpcError(
                BusinessException.of(reason, "test detail"));
        assertEquals(reason.grpcCode.toStatus().getCode(), e.getStatus().getCode());
    }

    @Test
    @DisplayName("трейлеры содержат ErrorInfo с reason и деталями")
    void trailersCarryErrorInfo() throws Exception {
        StatusRuntimeException e = ErrorFactory.toGrpcError(
                BusinessException.of(ErrorReason.CURRENCY_NOT_SUPPORTED, "bad",
                        java.util.Map.of("currency", "GBP")));

        Metadata trailers = e.getTrailers();
        assertNotNull(trailers);
        com.google.rpc.Status richStatus = trailers.get(
                io.grpc.protobuf.ProtoUtils.keyForProto(com.google.rpc.Status.getDefaultInstance()));
        assertNotNull(richStatus);
        assertEquals(Code.FAILED_PRECONDITION.value(), richStatus.getCode());

        ErrorInfo errorInfo = richStatus.getDetails(0).unpack(ErrorInfo.class);
        assertEquals(ErrorReason.CURRENCY_NOT_SUPPORTED.name(), errorInfo.getReason());
        assertEquals("GBP", errorInfo.getMetadataOrThrow("currency"));
    }
}
