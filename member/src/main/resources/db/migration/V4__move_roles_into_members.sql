-- 12.04 R2DBC 전환: R2DBC 는 컬렉션 테이블(@ElementCollection)을 매핑하지 않으므로
-- member_roles 테이블의 역할을 members.roles 배열 컬럼으로 옮긴다. (회원 한 행 = 애그리거트 하나)
ALTER TABLE members
    ADD COLUMN roles VARCHAR(20)[] NOT NULL DEFAULT '{USER}';

UPDATE members m
SET roles = r.roles
FROM (SELECT member_id, array_agg(role ORDER BY role) AS roles FROM member_roles GROUP BY member_id) r
WHERE r.member_id = m.id;

DROP TABLE member_roles;
