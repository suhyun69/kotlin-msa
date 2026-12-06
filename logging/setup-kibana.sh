#!/usr/bin/env bash
# Kibana 데이터 뷰 등록 (wikidocs 17.03): Discover 에서 바로 logs-msa-* 를 검색할 수 있게 한다.
# 같은 id 로 덮어쓰므로 여러 번 실행해도 된다.
set -euo pipefail

KIBANA_URL="${KIBANA_URL:-http://localhost:5601}"

curl -fsS -X POST "$KIBANA_URL/api/data_views/data_view" \
  -H 'kbn-xsrf: true' -H 'Content-Type: application/json' \
  -d '{
    "override": true,
    "data_view": {
      "id": "msa-logs",
      "name": "MSA 로그",
      "title": "logs-msa-*",
      "timeFieldName": "@timestamp"
    }
  }' > /dev/null

# Discover 를 열면 이 데이터 뷰가 먼저 보이도록
curl -fsS -X POST "$KIBANA_URL/api/data_views/default" \
  -H 'kbn-xsrf: true' -H 'Content-Type: application/json' \
  -d '{"data_view_id":"msa-logs","force":true}' > /dev/null

echo "Kibana 데이터 뷰 'MSA 로그'(logs-msa-*) 등록 → $KIBANA_URL/app/discover"
