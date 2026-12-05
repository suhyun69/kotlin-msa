-- 09.03 (V2) 이후 ~ 프로젝터 도입(09.04) 사이에 생긴 차이를 한 번 맞춘다.
-- 그 사이 만들어진 주문에는 생성 이벤트가 없고, 상태 변경도 읽기 모델에 반영되지 않았다.
-- 이후로는 프로젝터가 이벤트로 맞춘다.

-- 1) 빠진 주문 추가
INSERT INTO order_summaries (order_id, member_id, product_name, item_count, total_amount, status, ordered_at)
SELECT o.id,
       o.member_id,
       (SELECT i.product_name FROM order_items i WHERE i.order_id = o.id ORDER BY i.id LIMIT 1),
       (SELECT COUNT(*) FROM order_items i WHERE i.order_id = o.id),
       o.total_amount,
       o.status,
       COALESCE(o.created_at, CURRENT_TIMESTAMP)
FROM orders o
WHERE NOT EXISTS (SELECT 1 FROM order_summaries s WHERE s.order_id = o.id);

-- 2) 상태 맞추기
UPDATE order_summaries s
SET status = o.status
FROM orders o
WHERE o.id = s.order_id
  AND o.status <> s.status;
