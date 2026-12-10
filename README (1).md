# payment-grpc: gRPC-сервис учёта платежей (durable inbox, outbox, live-статусы)

Промышленные паттерны на gRPC: идемпотентный приём платежей через durable inbox,
outbox-публикация в Kafka, bidi-стриминг live-статусов через Redis, контракт
ошибок google.rpc.ErrorInfo, protovalidate в контракте, buf в CI, OpenTelemetry.

## Требуется только Docker
Сборка и запуск полностью контейнеризованы: локальные JDK и Maven не нужны.
```bash
docker compose up --build
```
- Jaeger UI:      http://localhost:16686 (сквозной трейс клиент -> сервер)
- Prometheus:     http://localhost:9091
- Grafana:        http://localhost:3000 (admin/admin), дашборд "Payment Service"
- grpcurl-смоук:  см. шаг 4 (на Windows — через Git Bash)

> Примечание для Windows/PowerShell: команды даны в однострочном формате —
> bash-перенос `\` в PowerShell не работает. bash-скрипты (`scripts/*.sh`)
> запускаются через Git Bash; если набрать просто `bash ...`, Windows может
> пробросить команду в WSL и получить «/bin/bash: No such file or directory».

## Проверка работоспособности (пошагово)

После `docker compose up --build`:

### 1. Контейнеры и их здоровье
```bash
docker compose ps
```
Ожидается: все сервисы `Up`; postgres, kafka и redis — со статусом `healthy`
(первые секунды после старта могут показывать `health: starting` — подождите).

### 2. Health Checking Protocol
```bash
grpcurl -plaintext localhost:9090 grpc.health.v1.Health/Check
```
Ожидается: `"status": "SERVING"`. Если ошибка соединения — сервис ещё поднимается
или упал; смотрите `docker compose logs payment-service`.

### 3. Server reflection и список сервисов
```bash
grpcurl -plaintext localhost:9090 list
```
Ожидается список из трёх сервисов:
```
grpc.health.v1.Health
grpc.reflection.v1.ServerReflection
payment.v1.PaymentService
```
Пустой список — reflection не зарегистрировался (см. комментарий в application.yml).

### 4. Функциональный smoke-тест (идемпотентность + ошибки)
```bash
& "C:\Program Files\Git\bin\bash.exe" scripts/grpcurl-smoke.sh
```
(если Git установлен в другое место — поправьте путь; проверка:
`where.exe git`)

Ожидается по шагам:
- `[1/4]` — тот же список из трёх сервисов, что в шаге 3;
- `[2/4]` — JSON вида `"status": "PAYMENT_STATUS_PENDING"` (или уже
  `PAYMENT_STATUS_COMPLETED`, если воркер успел обработать раньше ответа);
- `[3/4]` — ретрай тем же `x-idempotency-key`: тот же `request_id` и
  **тот же `payment_id`**, статус `PAYMENT_STATUS_COMPLETED`. Дубля нет;
- `[4/4]` — невалидный запрос (`amount_minor=0`) отклонён: grpcurl печатает
  ошибку со статусом `INVALID_ARGUMENT`, скрипт завершается строкой
  `OK: получена структурированная ошибка`. Код возврата 0.

Ключ `x-idempotency-key` генерируется свежим на каждый прогон
(`smoke-<unixtime>`), коллизий с прошлыми запусками нет.

### 5. Данные дошли до базы
```bash
docker compose exec postgres psql -U payment -d payment -c "SELECT payment_id, request_id, status, amount_minor FROM payment;"
```
Ожидается: по строке на каждый успешный платёж смоук-прогона, статус
`COMPLETED`, сумма — в минорных единицах (42500 = 425.00 RUB).

```bash
docker compose exec postgres psql -U payment -d payment -c "SELECT request_id, status, attempts FROM payment_inbox;"
```
Ожидается: для каждого ключа смоук-прогона — `DONE`, `attempts = 1`;
записей со статусом `FAILED` быть не должно.

Дополнительно (аудит событий; свежие события должны ссылаться на реальный
`payment_id` из таблицы payment):
```bash
docker compose exec postgres psql -U payment -d payment -c "SELECT payment_id, event_type FROM payment_event ORDER BY id DESC LIMIT 6;"
```

### 6. Outbox -> Kafka
```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 --topic payment.events --from-beginning --max-messages 5
```
Ожидается: до 5 JSON-сообщений событий платежей (поля `payment_id`,
`event_type` = `CREATED`/`COMPLETED` и т.п.), затем консюмер завершается сам.
Пустой вывод при непустом `payment_outbox` в БД — релей не публикует,
смотрите логи `outbox-relay`.

### 7. Метрики и дашборд
http://localhost:8081/actuator/prometheus — ожидается текстовый экспорт
метрик Prometheus: счётчики inbox (принято, обработано, отклонено) и
стандартные метрики JVM/Spring. Пустая страница или 404 — actuator не поднялся.

Grafana: http://localhost:3000 (admin/admin), дашборд "Payment Service";
графики inbox-счётчиков должны двигаться после смоук-прогона.

### 8. Сквозной трейсинг
Сделать несколько вызовов grpcurl или demo-клиентом, открыть
http://localhost:16686: трейс содержит спаны обеих сторон (gRPC client и
gRPC server), включая спаны ретраев. Ожидается: поиск по сервису
payment-service находит трейсы последних минут; если Jaeger пуст — проверьте
экспорт OTLP в логах payment-service.

### 9. Интеграционные тесты (нужен Docker)
```powershell
mvn verify -Pit
```
Ожидается: `BUILD SUCCESS`; в отчёте — `InboxFlowIT` (идемпотентность через
Testcontainers) и `InboxAvalancheIT` (лавина 5000 запросов), 0 failures/errors.
Требует работающий Docker Desktop.

## Хаос-сценарии

Скрипты в `scripts/` моделируют сбои и **выполняют проверки**, а не описывают
их: каждое утверждение сверяется с реальным состоянием БД, при расхождении
скрипт завершается с кодом 1. Это выполняемое подтверждение гарантий
«нет потерь, нет дублей» из постановки.

Требования: запущенный стек (`docker compose up -d`), установленный `grpcurl`.

### Порядок запуска

```bash
& "C:\Program Files\Git\bin\bash.exe" scripts/chaos-postgres-restart.sh   # менее деструктивный — первым
& "C:\Program Files\Git\bin\bash.exe" scripts/chaos-inbox.sh              # kill сервиса — вторым
```

### 11. Горизонтальное масштабирование
```bash
docker compose --profile scale up -d
docker compose ps
```
Ожидается: в списке — вторая реплика payment-service-2 рядом с первой,
обе `Up`; live-статусы ходят между репликами через Redis.

## Модули
- `proto-api` - контракт payment.v1 (Protobuf + protovalidate), общие metadata-ключи.
- `payment-service` - gRPC-сервер: durable inbox, outbox, аудит, reconcile, метрики.
- `payment-client` - демонстрационный клиент: retry policy, circuit breaker, деградация.

## Архитектура
    client --gRPC (x-idempotency-key)--> PaymentService
                                          |
                              CreatePayment: INSERT inbox (ON CONFLICT DO NOTHING)
                                          |
                              InboxProcessor: SKIP LOCKED, одна транзакция:
                              payment + events + outbox + статус inbox
                                          |
                     +--------------------+--------------------+
              OutboxRelay (Kafka)                LiveStatusBus (Redis pub/sub)
                     |                                            |
              audit / consumers                    LiveStatusRelay -> registry
                                                       -> LiveStatusSession (bidi)

## Реализация: ключевые инженерные решения
- **Durable inbox поверх SQL-гарантий.** Идемпотентность живёт в БД, а не в коде:
  unique constraint на `request_id`, `INSERT ... ON CONFLICT DO NOTHING`,
  `FOR UPDATE SKIP LOCKED`, бэкофф ретраев через `next_attempt_at`. Слой доступа —
  Spring Data JDBC + `JdbcTemplate` для двух мест, где декларативный слой не тянет
  (claim с SKIP LOCKED и ON CONFLICT-вставка): плоские records без связей не тянут
  на JPA-агрегаты, а каждое сохранение — явный SQL с проверяемым поведением.
- **Воркеры inbox — виртуальные потоки** (Java 21): их работа почти целиком
  состоит из блокирующих JDBC-вызовов, которые на виртуальных потоках не занимают
  платформенные нити. Фиксированный размер пула (`worker-pool-size`) сохраняет
  ограничение конкуренции за БД — меняется носитель, а не семантика.
- **Backpressure без busy-wait.** Server-streaming (`ListPaymentEvents`) ждёт
  готовности клиента через `setOnReadyHandler` + monitor wait: gRPC-поток не
  крутит `Thread.sleep`-поллинг, а прерывание/отмена корректно завершают поток
  без `onNext` на неготовом observer.
- **Единый стек JSON.** Весь сервис — на Jackson 3 (`tools.jackson`, дефолт
  Boot 4): live-шина, релей Redis и аудит сериализуют records одним
  автоконфигурированным `ObjectMapper`; ручной бин Jackson 2 отсутствует.
- **Единая точка маппинга статусов.** Строка БД -> протокольный `PaymentStatus` —
  только `PaymentProtoMapper.paymentStatus` (используется и API-ответами, и
  live-статусами): маппинг в ответах приёма и стримах не может разъехаться.
- **Имена метрик — константы.** Все метрики объявлены в `PaymentMetrics`
  (имена, теги, значения тегов): опечатка в литерале не может молча разъехаться
  с Grafana-дашбордом.
- **Кэш метрик вместо SQL на scrape.** Гауты inbox обновляются по расписанию
  (`payment.metrics.refresh-interval-ms`): scrape Prometheus не выполняет SQL;
  счётчики регистрируются при старте — серии существуют с нулями до первого
  трафика, дашборд не ловит "missing series".

## Контракт ошибок
Бизнес-ошибки возвращают статус gRPC + `google.rpc.ErrorInfo` в details:
`reason` = ErrorReason (VALIDATION_FAILED, IDEMPOTENCY_KEY_REQUIRED,
CURRENCY_NOT_SUPPORTED, PAYMENT_NOT_FOUND, INBOX_OVERFLOW, TENANT_CAP_EXCEEDED),
`metadata` - детали (currency, cap, max_depth).

## Граница exactly-once
At-least-once на каждом шаге + идемпотентность = exactly-once эффект в границах
системы. Полный exactly-once end-to-end (включая произвольного клиента)
недостижим: клиент обязан ретраить с тем же `x-idempotency-key`. Дубли в outbox
возможны при падении между публикацией и отметкой - consumer идемпотентен.
Read-only методы и стриминг истории не очерёдываются - осознанное решение.

## CI
`.gitlab-ci.yml`: этапы `lint` (buf lint + buf breaking на MR), `build`
(Maven: юнит-тесты и сборка всех модулей, `mvn verify`) и опциональный
`docker-build` (сборка образов тем же multi-stage Dockerfile, что и локально —
требует раннер с Docker; на шаред-раннерах gitlab.com docker-in-docker
ограничен, поэтому интеграционные тесты и docker-build выполняются локально —
схема зафиксирована осознанно).

- `buf.yaml` (v2) в корне: модуль `proto-api/src/main/protobuf`, зависимость
  `bufbuild/protovalidate`, набор правил STANDARD, breaking-политика FILE.
- `buf.lock` коммитится рядом с `buf.yaml` (один раз локально: `buf dep update`)
  — без него `buf lint` в CI не разрешит зависимость.
- `buf breaking` сравнивается с `main` того же репозитория (`.git#branch=main`);
  в образе `bufbuild/buf` нет git — джоба доставляет его сама.
- Сгенерированные Protobuf-классы в репозиторий не коммитятся (генерация в
  build-фазе Maven) — проверка «актуальности закоммиченного кода» не требуется:
  осознанное решение.

## Масштабируемость
Unary-методы stateless - масштабируются за балансировщиком. Bidi-стриминг:
сессия привязана к реплике, состояние вынесено в Redis (LiveStatusBus/Relay).
Две реплики: `docker compose --profile scale up -d`. Долгоживущие HTTP/2
соединения ломают round-robin на L4 - keepalive настроен в клиенте.

## Хаос-матрица (каждый паттерн подтверждён тестом, а не README)
- `InboxFlowIT` - ретрай возвращает тот же payment_id, дублей нет (этап 3).
- `InboxAvalancheIT` - лавина 5000: избыток отклонён явно, дублей нет,
  после снятия нагрузки очередь освобождается (этап 8).
- `LiveStatusSessionTest` - переполнение буфера/отмена; graceful shutdown
  стримов закрывает сессии явным onCompleted (этапы 4 и 10).
- `SchemaEvolutionTest` - старые payload читаются новым кодом (этап 9).
- `scripts/chaos-postgres-restart.sh` - рестарт PostgreSQL посреди приёма.
- `scripts/chaos-network.sh` - Toxiproxy: латентность 2с, ретраи и breaker.
- `scripts/chaos-inbox.sh` - kill payment-service на пике нагрузки.

## Тесты
    mvn clean install          # юнит-тесты, без Docker
    mvn verify -Pit            # интеграционные (Testcontainers), нужен Docker

## Инфраструктура стенда
- Kafka - официальный образ `apache/kafka:4.0.0` (KRaft, без ZooKeeper);
  публичный каталог Bitnami закрыт с конца 2025, bitnami-теги недоступны.
- Конфигурация kafka-брокера: replication factor 1 для системных топиков -
  обязательна на одиночном брокере, иначе авто-создание топиков падает.
- Docker-сборка сервисов: контекст - корень репозитория (`context: .`,
  dockerfile по пути модуля), Dockerfile-ы копируют все три модуля.

## Осознанные решения
- Auth/JWT, mTLS - не входят в постановку: Compose-стенд.
- Отдельный rate limiting поглощён переполнением durable inbox.
- Связка аудита со стартером проекта 4 (профиль real) - опциональный апгрейд,
  сервис полностью работает в demo-режиме.
- TTL записи inbox реализован как возраст старейшей pending-записи
  (`payment.inbox.oldest_pending_hours`) - метка для алертов; платёж при
  истечении не отменяется (см. «Граница exactly-once»).

## Residual risks (проверить при первом прогоне стенда)
- Сборка и юнит-тесты зелёные; оставшиеся пункты требуют живого стенда
  (проверка по разделу выше).
- Свойство `spring.grpc.server.reflection-enabled` и ручной бин
  GrpcReflectionService: если автоконфигурация spring-grpc поднимает
  reflection сама - удалить ручной бин (см. комментарий в application.yml).
- Testcontainers 2.x: классы в новых пакетах; если GenericContainer переехал -
  правка импорта в InboxAvalancheIT.
- `buf.lock` - создаётся локально (`buf dep update`) и коммитится рядом с
  `buf.yaml`; в CI мутирующих команд нет.
- ProtoReflectionService deprecated в grpc-java 1.86 (замена - v1-вариант);
  предупреждение компиляции, на работу не влияет.
- Windows: bash-скрипты требуют Git Bash, прямой вызов `bash` без WSL-дистрибутива
  падает с «/bin/bash: No such file or directory».
