package com.example.payment.config;

import com.example.payment.interceptor.GrpcExceptionInterceptor;
import com.example.payment.interceptor.MetaContextServerInterceptor;
import com.example.payment.interceptor.ProtovalidateServerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Интерцепторы как бины: Boot 4.1 grpc-автоконфигурация резолвит
 * классы из @GrpcService(interceptors = ...) по типу из контекста.
 * Порядок задаётся списком в атрибуте @GrpcService на PaymentGrpcService,
 * поэтому @Order здесь больше не нужен.
 */
@Configuration
public class GrpcServerConfig {

    @Bean
    MetaContextServerInterceptor metaContextInterceptor() {
        return new MetaContextServerInterceptor();
    }

    @Bean
    ProtovalidateServerInterceptor protovalidateInterceptor() {
        return new ProtovalidateServerInterceptor();
    }

    @Bean
    GrpcExceptionInterceptor exceptionInterceptor() {
        return new GrpcExceptionInterceptor();
    }
}
