-- 역할 기반 인가(04.04)를 위한 회원 역할 테이블. 회원 1명이 여러 역할을 가질 수 있다.
CREATE TABLE member_roles
(
    member_id BIGINT      NOT NULL REFERENCES members (id) ON DELETE CASCADE,
    role      VARCHAR(20) NOT NULL,
    PRIMARY KEY (member_id, role)
);

-- 기존 회원은 모두 USER 역할
INSERT INTO member_roles (member_id, role)
SELECT id, 'USER'
FROM members;
