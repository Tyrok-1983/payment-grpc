package com.example.payment.live;

import com.example.payment.v1.OperationStatus;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.ServerCallStreamObserver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Критерии этапа 4: переполнение буфера закрывает сессию явно, отмена отписывает. */
class LiveStatusSessionTest {

    @SuppressWarnings("unchecked")
    private ServerCallStreamObserver<OperationStatus> observer() {
        ServerCallStreamObserver<OperationStatus> so = mock(ServerCallStreamObserver.class);
        when(so.isCancelled()).thenReturn(false);
        when(so.isReady()).thenReturn(true);
        return so;
    }

    @Test
    @DisplayName("переполнение буфера -> RESOURCE_EXHAUSTED и снятие с регистрации")
    void overflowClosesSessionExplicitly() {
        ServerCallStreamObserver<OperationStatus> so = observer();
        LiveStatusRegistry registry = new LiveStatusRegistry();
        LiveStatusSession session = new LiveStatusSession("t1", so, registry, 1);
        session.start();
        assertEquals(1, registry.size());

        session.enqueue("k1", "DONE", null);
        session.enqueue("k2", "DONE", null); // буфер на 1 - второй должен уронить сессию

        ArgumentCaptor<Throwable> captor = ArgumentCaptor.forClass(Throwable.class);
        verify(so, atLeastOnce()).onError(captor.capture());
        assertTrue(captor.getValue() instanceof StatusRuntimeException sre
                        && sre.getStatus().getCode() == Status.Code.RESOURCE_EXHAUSTED,
                "ожидался RESOURCE_EXHAUSTED");
        assertEquals(0, registry.size());
    }

    @Test
    @DisplayName("stop() снимает сессию с регистрации")
    void stopUnregisters() {
        ServerCallStreamObserver<OperationStatus> so = observer();
        LiveStatusRegistry registry = new LiveStatusRegistry();
        LiveStatusSession session = new LiveStatusSession("t1", so, registry, 8);
        session.start();
        session.stop();
        assertEquals(0, registry.size());
    }

    @Test
    @DisplayName("matches: сессия тенанта не принимает чужие события")
    void matchesFiltersTenant() {
        ServerCallStreamObserver<OperationStatus> so = observer();
        LiveStatusSession session = new LiveStatusSession("t1", so, new LiveStatusRegistry(), 8);
        assertTrue(session.matches("t1"));
        assertFalse(session.matches("t2"));
    }
}
