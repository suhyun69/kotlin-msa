-- 분산 추적 (wikidocs 17.04): 이벤트를 만든 요청·메시지의 추적 컨텍스트 (W3C traceparent, 예: 00-{traceId 32자}-{spanId 16자}-01)
-- Debezium 이 Kafka 헤더 traceparent 로 싣는다 → 받는 서비스가 같은 traceId 로 이어서 처리·로그
ALTER TABLE outbox ADD COLUMN traceparent VARCHAR(55);
