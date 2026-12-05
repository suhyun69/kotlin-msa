-- 주문 SAGA 재고 차감 처리 기록 (10.05): 주문당 한 번만 차감하기 위한 멱등성 키
-- 같은 결제 완료 이벤트가 다시 와도 (재시도·리밸런싱) 이미 기록이 있으면 건너뛴다.
CREATE TABLE stock_deductions
(
    order_id     BIGINT PRIMARY KEY,
    result       VARCHAR(20) NOT NULL, -- DECREASED, FAILED
    reason       VARCHAR(500),         -- FAILED 일 때 실패 이유
    processed_at TIMESTAMP   NOT NULL
);
