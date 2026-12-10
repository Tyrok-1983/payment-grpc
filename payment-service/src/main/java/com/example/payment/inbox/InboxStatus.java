package com.example.payment.inbox;

/**
 * Статусы записи durable inbox. Строковые значения - контракт таблицы
 * payment_inbox и внешних наблюдаемых систем (метрики, сверка ReconcileJob):
 * менять их нельзя, менять способ ссылки на них - можно и нужно.
 */
public final class InboxStatus {

    /** В очереди на обработку. */
    public static final String PENDING = "PENDING";

    /** Обработка завершена, результат в result_payment_id. */
    public static final String DONE = "DONE";

    /** Исчерпаны попытки (яд), запись отброшена. */
    public static final String FAILED = "FAILED";

    private InboxStatus() {
    }
}
