-- 취소 사유 (wikidocs 10.04): SAGA 보상으로 취소된 주문은 왜 취소됐는지 남긴다 (예: 재고 부족). 고객 취소는 비워 둔다
ALTER TABLE orders ADD COLUMN cancel_reason VARCHAR(500);
