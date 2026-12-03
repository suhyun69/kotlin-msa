.PHONY: up down restart logs ps clean db

GATEWAY_PORT ?= 8080
MEMBER_PORT ?= 8081
export GATEWAY_PORT MEMBER_PORT

# 헬스 체크 대기: $(call wait_up,이름,URL)
define wait_up
	@printf "$(1) 기동 대기"; \
	for i in $$(seq 1 60); do \
		if curl -fs $(2) | grep -q '"UP"'; then echo " → UP ($(2))"; exit 0; fi; \
		printf "."; sleep 2; \
	done; \
	echo " → 시간 초과. 'make logs s=$(1)'로 확인하세요."; exit 1
endef

## DB 구동 → Flyway 스키마 초기화 → member → gateway 기동, 헬스 체크 통과까지 대기
up:
	docker compose up -d --build
	$(call wait_up,member,http://localhost:$(MEMBER_PORT)/actuator/health)
	$(call wait_up,gateway,http://localhost:$(GATEWAY_PORT)/actuator/health)

## 컨테이너 중지 (DB 데이터 유지)
down:
	docker compose down

restart: down up

## 로그 보기 (예: make logs s=gateway, 기본은 전체)
logs:
	docker compose logs -f $(s)

ps:
	docker compose ps

## 컨테이너 + DB 볼륨 삭제 (데이터 초기화)
clean:
	docker compose down -v

## psql 접속
db:
	docker compose exec member-db psql -U member -d member
