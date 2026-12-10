#!/usr/bin/env bash
# Kill payment-service на пике приёма платежей: принятые операции не теряются,
# дублей нет, после рестарта очередь дообрабатывается.
# Проверки выполняются, а не печатаются: расхождение -> exit 1.
set -euo pipefail

WAIT_TIMEOUT=120   # секунд ожидания дообработки очереди после рестарта
N=10               # сколько операций принять до kill'а

assert_eq() {
  local actual="$1" expected="$2" what="$3"
  if [ "$actual" != "$expected" ]; then
    echo "ОШИБКА: $what = $actual (ожидалось $expected)"; exit 1
  fi
  echo "OK: $what = $expected"
}

psql_int() {
  docker compose exec -T postgres psql -U payment -d payment -tA -c "$1"
}

echo "[1/4] Приём $N платежей до kill'а"
for i in $(seq 1 "$N"); do
  grpcurl -plaintext -H "x-tenant-id: chaos" -H "x-idempotency-key: chaos-kill-$i" \
    -d '{"tenant_id":"chaos","currency":"RUB","amount_minor":100}' \
    localhost:9090 payment.v1.PaymentService/CreatePayment || true
done
# Фиксируем снимок состояния inbox ПЕРЕД kill'ом: сколько записей принято
accepted_before=$(psql_int "SELECT count(*) FROM payment_inbox WHERE request_id LIKE 'chaos-kill-%';")
echo "  снимок: $accepted_before записей в inbox до kill'а"

echo "[2/4] Kill payment-service посреди приёма/обработки"
docker compose kill payment-service

echo "[3/4] Рестарт и ожидание готовности (healthcheck)"
docker compose up -d payment-service
for i in $(seq 1 60); do
  health=$(docker inspect --format='{{.State.Health.Status}}' "$(docker compose ps -q payment-service)" 2>/dev/null || echo "unknown")
  [ "$health" = "healthy" ] && break
  sleep 2
done
if [ "$health" != "healthy" ]; then
  echo "ОШИБКА: сервис не стал healthy за 120s (status: $health)"; exit 1
fi
echo "  сервис healthy"

echo "[4/4] Ожидание дообработки очереди (таймаут ${WAIT_TIMEOUT}s)"
elapsed=0
while :; do
  pending=$(psql_int "SELECT count(*) FROM payment_inbox WHERE status = 'PENDING';")
  [ "$pending" = "0" ] && break
  if [ "$elapsed" -ge "$WAIT_TIMEOUT" ]; then
    echo "ОШИБКА: очередь не разгреблась за ${WAIT_TIMEOUT}s, pending = $pending"; exit 1
  fi
  sleep 5; elapsed=$((elapsed + 5))
done
echo "  очередь пуста"

# Утверждение 1: все принятые до kill'а операции дообработаны (не потерялись)
done_keys=$(psql_int "SELECT count(*) FROM payment_inbox WHERE request_id LIKE 'chaos-kill-%' AND status = 'DONE';")
assert_eq "$done_keys" "$accepted_before" "операции, дообработанные после kill'а"

# Утверждение 2: дублей ключей в inbox нет
dups_inbox=$(psql_int "SELECT count(*) - count(DISTINCT request_id) FROM payment_inbox;")
assert_eq "$dups_inbox" "0" "дубли request_id в таблице payment_inbox"

# Утверждение 3: дублей платежей нет
dups=$(psql_int "SELECT count(*) - count(DISTINCT request_id) FROM payment;")
assert_eq "$dups" "0" "дубли платежей в таблице payment"

# Утверждение 4: каждой DONE-записи inbox соответствует реальный платёж
orphans=$(psql_int """
SELECT count(*) FROM payment_inbox i
WHERE i.request_id LIKE 'chaos-kill-%' AND i.status = 'DONE' AND i.result_payment_id IS NOT NULL
AND NOT EXISTS (SELECT 1 FROM payment p WHERE p.payment_id = i.result_payment_id);
""")
assert_eq "$orphans" "0" "DONE-записи inbox без платежа"

echo "ХАОС-ПРОВЕРКА ПРОЙДЕНА: kill сервиса не потерял и не продублировал платежи"
