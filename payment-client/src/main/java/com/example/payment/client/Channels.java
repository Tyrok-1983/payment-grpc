package com.example.payment.client;

/**
 * Имена каналов клиента. Единая точка, чтобы строка не дублировалась
 * в кастомайзере канала и в гейтвее — рассинхрон здесь ломает запуск.
 */
public final class Channels {

    /** Канал к сервису платежей. */
    public static final String PAYMENT_SERVER = "payment-server";

    private Channels() {
    }
}
