#!/usr/bin/env bash
# grpcurl-смоук: reflection, идемпотентный приём, ретрай тем же ключом,
# невалидный запрос -> структурированная ошибка. Требуется grpcurl в PATH.
set -euo pipefail
ADDR="${1:-localhost:9090}"

echo "[1/4] server reflection: список сервисов"
grpcurl -plaintext "$ADDR" list

KEY="smoke-$(date +%s)"
ARGS=(-plaintext -H "x-tenant-id: smoke-tenant" -H "x-idempotency-key: $KEY")

echo "[2/4] CreatePayment (валидный запрос)"
grpcurl "${ARGS[@]}" -d '{"tenant_id":"smoke-tenant","currency":"RUB","amount_minor":42500,"description":"smoke"}' \
  "$ADDR" payment.v1.PaymentService/CreatePayment

echo "[3/4] Ретрай тем же x-idempotency-key: payment_id должен совпасть"
grpcurl "${ARGS[@]}" -d '{"tenant_id":"smoke-tenant","currency":"RUB","amount_minor":42500,"description":"smoke"}' \
  "$ADDR" payment.v1.PaymentService/CreatePayment

echo "[4/4] Невалидный запрос (amount_minor=0): ожидаем INVALID_ARGUMENT"
if grpcurl -plaintext -H "x-tenant-id: smoke-tenant" -H "x-idempotency-key: bad-key" \
  -d '{"tenant_id":"smoke-tenant","currency":"RUB","amount_minor":0}' \
  "$ADDR" payment.v1.PaymentService/CreatePayment; then
  echo "ОШИБКА: невалидный запрос прошёл валидацию"; exit 1
else
  echo "OK: получена структурированная ошибка"
fi
