-- 주문 목록 조회 전용 읽기 모델 (wikidocs 09.03, CQRS 의 Query 쪽)
-- 쓰기 모델(orders + order_items)과 분리된 비정규화 테이블: 목록 화면에 필요한 값만 조인·계산해 둔다.
-- 쓰기 모델과 FK 로 묶지 않는다 (나중에 다른 저장소로 옮길 수 있도록). 동기화는 09.04 의 프로젝터가 맡는다.
CREATE TABLE order_summaries
(
    order_id     BIGINT PRIMARY KEY,                     -- 쓰기 모델의 주문 ID 를 그대로 사용
    member_id    BIGINT       NOT NULL,
    product_name VARCHAR(200) NOT NULL,                  -- 대표 상품명 (첫 번째 주문 항목)
    item_count   INTEGER      NOT NULL,                  -- 주문 항목 수 ("키보드 외 1건" 표시용)
    total_amount BIGINT       NOT NULL,
    status       VARCHAR(20)  NOT NULL,
    ordered_at   TIMESTAMP    NOT NULL
);

-- 목록 조회 쿼리(회원별 최신순)에 맞춘 인덱스 하나로 끝난다 (조인 없음)
CREATE INDEX idx_order_summaries_member ON order_summaries (member_id, ordered_at DESC);

-- 이 마이그레이션 이전에 만들어진 주문을 한 번 옮겨 둔다 (이후 주문은 09.04 프로젝터가 채움)
INSERT INTO order_summaries (order_id, member_id, product_name, item_count, total_amount, status, ordered_at)
SELECT o.id,
       o.member_id,
       (SELECT i.product_name FROM order_items i WHERE i.order_id = o.id ORDER BY i.id LIMIT 1),
       (SELECT COUNT(*) FROM order_items i WHERE i.order_id = o.id),
       o.total_amount,
       o.status,
       COALESCE(o.created_at, CURRENT_TIMESTAMP)
FROM orders o;
