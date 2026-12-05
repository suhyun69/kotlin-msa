-- 트랜잭셔널 아웃박스 발신함 (wikidocs 11.04)
-- 비즈니스 데이터와 같은 트랜잭션으로 INSERT → Debezium 이 WAL 에서 읽어 Kafka 로 발행 (debezium/connectors/*-outbox.json)
CREATE TABLE outbox
(
    id             UUID PRIMARY KEY,
    aggregate_type VARCHAR(50)  NOT NULL, -- Kafka 헤더 aggregateType
    aggregate_id   VARCHAR(100) NOT NULL, -- Kafka 키 (orderId)
    event_type     VARCHAR(100) NOT NULL, -- Kafka 헤더 eventType
    topic          VARCHAR(200) NOT NULL, -- 보낼 토픽
    payload        TEXT         NOT NULL, -- 이벤트 JSON = Kafka 값 (jsonb 는 키 순서·공백이 바뀌므로 그대로 보관)
    created_at     TIMESTAMP    NOT NULL
);

-- 보관 기간이 지난 행 정리용 (OutboxCleaner)
CREATE INDEX idx_outbox_created_at ON outbox (created_at);
