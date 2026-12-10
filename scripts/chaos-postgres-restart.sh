#!/usr/bin/env bash
# Рестарт PostgreSQL посреди приёма платежей: принятые операции не теряются,
# дублей нет, после восстановления очередь дообрабатывается.
# Проверки выполняются, а не печатаются: расхождение -> exit 1.
set -euo pipefail

WAIT_TIMEOUT=120   # секунд ожидания дообработки очереди после рестарта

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

echo "[1/3] Приём платежей до рестарта"
for i in $(seq 1 5); do
  grpcurl -plaintext -H "x-tenant-id: chaos" -H "x-idempotency-key: chaos-pg-$i" \
    -d '{"tenant_id":"chaos","currency":"RUB","amount_minor":100}' \
    localhost:9090 payment.v1.PaymentService/CreatePayment || true
done
echo "  принято 5 операций (часть из них могла ещё не обработаться)"

echo "[2/3] Рестарт PostgreSQL"
docker compose restart postgres
# Ждём готовности БД (pg_isready), а не фиксированного sleep
for i in $(seq 1 30); do
  if docker compose exec -T postgres pg_isready -U payment -d payment >/dev/null 2>&1; then
    break
  fi
  sleep 2
done

echo "[3/3] Ожидание дообработки очереди (таймаут ${WAIT_TIMEOUT}s)"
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

# Утверждение 1: дублей платежей нет (критерий «нет потерь, нет дублей»)
dups=$(psql_int "SELECT count(*) - count(DISTINCT request_id) FROM payment;")
assert_eq "$dups" "0" "дубли платежей в таблице payment"

# Утверждение 2: дублей ключей в inbox нет
dups_inbox=$(psql_int "SELECT count(*) - count(DISTINCT request_id) FROM payment_inbox;")
assert_eq "$dups_inbox" "0" "дубли request_id в таблице payment_inbox"

# Утверждение 3: все 5 принятых операций дошли до статуса DONE (не потерялись)
done_keys=$(psql_int "SELECT count(*) FROM payment_inbox WHERE request_id LIKE 'chaos-pg-%' AND status = 'DONE';")
assert_eq "$done_keys" "5" "операции, дообработанные после рестарта"

echo "ХАОС-ПРОВЕРКА ПРОЙДЕНА: рестарт PostgreSQL не потерял и не продублировал платежи"
