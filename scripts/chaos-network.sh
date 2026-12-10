#!/usr/bin/env bash
# Сетевые сбои через Toxiproxy: латентность 2с +/- 0.5с на канале к сервису.
# Требуется: docker compose --profile chaos up -d
set -euo pipefail
API=http://localhost:8474

echo "[1/2] Создаём прокси grpc: 6666 -> payment-service:9090 и включаем латентность"
curl -sf -X POST "$API/proxies" -d '{"name":"grpc","listen":"0.0.0.0:6666","upstream":"payment-service:9090","enabled":true}' >/dev/null
curl -sf -X POST "$API/proxies/grpc/post/toxics" -d '{"name":"latency","type":"latency","attributes":{"latency":2000,"jitter":500}}' >/dev/null

echo "[2/2] Канал порезан. Проверьте дедлайны/ретраи клиента:"
echo "  grpcurl -plaintext localhost:6666 list"
echo "Снять токсик: curl -s -X DELETE $API/proxies/grpc/post/toxics/latency"
