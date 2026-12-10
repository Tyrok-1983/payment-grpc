//package com.example.payment.config;
//
//import com.fasterxml.jackson.databind.ObjectMapper;
//import org.springframework.context.annotation.Bean;
//import org.springframework.context.annotation.Configuration;
//
///**
// * Jackson 2 ObjectMapper объявлен явно: в Boot 4 автоконфигурация
// * создаёт JsonMapper (Jackson 3), а старый ObjectMapper - только через
// * deprecated-модуль spring-boot-jackson2. Наш код (outbox, relay)
// * работает на Jackson 2, поэтому бин держим сами.
// */
//@Configuration
//public class JacksonConfig {
//
//    @Bean
//    ObjectMapper objectMapper() {
//        return new ObjectMapper();
//    }
//}
