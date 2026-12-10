package com.example.payment.client;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/**
 * Мост Guava ListenableFuture -> java.util.concurrent.CompletableFuture.
 * Слушатель ставится на directExecutor: уведомление приходит из сети,
 * дополнительных пулов не создаём. Ошибки маппятся 1:1: ExecutionException
 * разворачивается в первопричину, чтобы вызывающий код видел реальное
 * исключение (например StatusRuntimeException), а не обёртку.
 */
public final class GrpcFutures {

    private GrpcFutures() {
    }

    /**
     * Преобразует ListenableFuture в CompletableFuture.
     *
     * @param future исходный future Guava
     * @param <T>    тип результата
     * @return совместимый CompletableFuture с тем же результатом
     */
    public static <T> CompletableFuture<T> toCompletableFuture(ListenableFuture<T> future) {
        CompletableFuture<T> result = new CompletableFuture<>();
        future.addListener(() -> {
            try {
                result.complete(future.get());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                result.completeExceptionally(e);
            } catch (ExecutionException e) {
                result.completeExceptionally(e.getCause() != null ? e.getCause() : e);
            }
        }, MoreExecutors.directExecutor());
        return result;
    }
}
