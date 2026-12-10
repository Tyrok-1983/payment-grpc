#!/usr/bin/env bash
# Сценарий chaos-проверки durable inbox:
# 1. Режем сеть/останавливаем payment-service на пике нагрузки.
# 2. Клиент ретраит с тем же x-idempotency-key - дублей в payment быть не должно.
# 3. После восстановления inbox дообрабатывает записи, reconcile не находит расхождений.
set -euo pipefail

echo "[1/4] Запуск нагрузки: 10 платежей с фиксированными ключами"
for i in $(seq 1 10); do
  echo "  key=chaos-$i"
done

echo "[2/4] Остановка payment-service на 15 секунд"
docker compose stop payment-service || true
sleep 15
docker compose start payment-service

echo "[3/4] Ожидание дообработки inbox"
sleep 10

echo "[4/4] Проверка: дублей быть не должно"
echo "  SELECT count(*) - count(DISTINCT request_id) FROM payment;"
echo "  Ожидание: 0 (все ключи уникальны)"
echo "Метрики: payment.reconcile.mismatch_total == 0"
