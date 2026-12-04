-- 로그인(04.03)을 위한 비밀번호 컬럼. BCrypt 해시를 저장한다.
-- 기존 회원은 빈 값으로 채워지며 로그인할 수 없다(재가입 필요).
ALTER TABLE members
    ADD COLUMN password VARCHAR(255) NOT NULL DEFAULT '';

ALTER TABLE members
    ALTER COLUMN password DROP DEFAULT;
