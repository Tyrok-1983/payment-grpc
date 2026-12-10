package com.example.payment.metrics;

/**
 * Имена метрик и тегов - единая точка. По образцу InboxStatus и GrpcMetadata:
 * строковый литерал с опечаткой сейчас молча разъезжается с Grafana-дашбордом
 * (серия существует, а на панели её нет), константа делает рассинхрон невозможным.
 * Прометеевский суффикс _total не входит в имя: его добавляет сам Prometheus.
 */
public final class PaymentMetrics {

    /** Счётчик принятых в inbox операций. */
    public static final String INBOX_ACCEPTED = "payment.inbox.accepted";

    /** Счётчик успешно обработанных записей inbox. */
    public static final String INBOX_PROCESSED = "payment.inbox.processed";

    /** Счётчик отклонённых при приёме операций (тег reason). */
    public static final String INBOX_REJECTED = "payment.inbox.rejected";

    /** Счётчик ретраев ключа до готовности результата. */
    public static final String INBOX_DEDUP_PENDING = "payment.inbox.dedup_pending";

    /** Счётчик ядовитых записей, исчерпавших попытки. */
    public static final String INBOX_POISONED = "payment.inbox.poisoned";

    /** Счётчик расхождений сверки inbox/payment (тег kind). */
    public static final String RECONCILE_MISMATCH = "payment.reconcile.mismatch";

    /** Счётчик потерянных событий аудита. */
    public static final String AUDIT_DROPPED = "payment.audit.dropped";

    /** Счётчик неудач публикации в live-шину. */
    public static final String LIVE_PUBLISH_FAILED = "payment.live.publish_failed";

    /** Имя тега причины отклонения приёма. */
    public static final String TAG_REASON = "reason";

    /** Имя тега вида расхождения reconcile. */
    public static final String TAG_KIND = "kind";

    /** Значение тега reason: переполнение глобальной глубины очереди. */
    public static final String REASON_INBOX_OVERFLOW = "INBOX_OVERFLOW";

    /** Значение тега reason: превышение per-tenant cap. */
    public static final String REASON_TENANT_CAP = "TENANT_CAP";

    /** Значение тега kind: inbox DONE без существующего платежа. */
    public static final String KIND_INBOX_WITHOUT_PAYMENT = "inbox_without_payment";

    /** Значение тега kind: платёж без завершённой inbox-записи. */
    public static final String KIND_PAYMENT_WITHOUT_INBOX = "payment_without_inbox";

    private PaymentMetrics() {
    }
}
