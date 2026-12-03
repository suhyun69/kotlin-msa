.PHONY: up down restart logs ps clean db

MEMBER_PORT ?= 8081
export MEMBER_PORT
HEALTH_URL := http://localhost:$(MEMBER_PORT)/actuator/health

## DB 구동 → Flyway 스키마 초기화 → member API 구동, 헬스 체크 통과까지 대기
up:
	docker compose up -d --build
	@printf "member API 기동 대기"; \
	for i in $$(seq 1 60); do \
		if curl -fs $(HEALTH_URL) | grep -q '"UP"'; then echo " → UP ($(HEALTH_URL))"; exit 0; fi; \
		printf "."; sleep 2; \
	done; \
	echo " → 시간 초과. 'make logs'로 확인하세요."; exit 1

## 컨테이너 중지 (DB 데이터 유지)
down:
	docker compose down

restart: down up

logs:
	docker compose logs -f member

ps:
	docker compose ps

## 컨테이너 + DB 볼륨 삭제 (데이터 초기화)
clean:
	docker compose down -v

## psql 접속
db:
	docker compose exec member-db psql -U member -d member
