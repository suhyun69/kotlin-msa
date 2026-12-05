#!/usr/bin/env bash
# Debezium 커넥터 등록 (wikidocs 11.04 트랜잭셔널 아웃박스)
# debezium/connectors/<이름>.json 을 Kafka Connect 에 PUT 한다. (이미 있으면 설정 갱신 → 여러 번 실행해도 됨)
# outbox 테이블이 있어야 하므로 각 서비스가 기동(Flyway)한 뒤에 실행한다. make up 이 자동으로 부른다.
set -euo pipefail
CONNECT_URL="${CONNECT_URL:-http://localhost:8086}"
CONNECTORS_DIR="$(dirname "$0")/connectors"

printf "Kafka Connect 대기"
for _ in $(seq 1 60); do
  if curl -fs "$CONNECT_URL/connectors" > /dev/null; then break; fi
  printf "."
  sleep 2
done
echo

for file in "$CONNECTORS_DIR"/*.json; do
  name="$(basename "$file" .json)"
  curl -fs -X PUT -H "Content-Type: application/json" --data @"$file" "$CONNECT_URL/connectors/$name/config" > /dev/null
  printf "%s 등록" "$name"
  state=""
  for _ in $(seq 1 30); do
    status="$(curl -s "$CONNECT_URL/connectors/$name/status")"
    if echo "$status" | grep -q '"state":"FAILED"'; then state="FAILED"; break; fi
    if echo "$status" | grep -q '"tasks":\[{"id":0,"state":"RUNNING"'; then state="RUNNING"; break; fi
    printf "."
    sleep 1
  done
  if [ "$state" != "RUNNING" ]; then
    echo " → ${state:-시간 초과}: $status"
    exit 1
  fi
  echo " → RUNNING"
done
