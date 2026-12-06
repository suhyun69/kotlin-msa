.PHONY: up down restart logs ps clean db connectors up-logging down-logging

GATEWAY_PORT ?= 8080
MEMBER_PORT ?= 8081
PRODUCT_PORT ?= 8082
ORDER_PORT ?= 8083
PAYMENT_PORT ?= 8084
SHIPPING_PORT ?= 8085
CONSUL_PORT ?= 8500
CONFIG_PORT ?= 8888
CONNECT_PORT ?= 8086
ELASTICSEARCH_PORT ?= 9200
KIBANA_PORT ?= 5601
export GATEWAY_PORT MEMBER_PORT PRODUCT_PORT ORDER_PORT PAYMENT_PORT SHIPPING_PORT CONSUL_PORT CONFIG_PORT CONNECT_PORT ELASTICSEARCH_PORT KIBANA_PORT

# 헬스 체크 대기: $(call wait_up,이름,URL)
define wait_up
	@printf "$(1) 기동 대기"; \
	for i in $$(seq 1 60); do \
		if curl -fs $(2) | grep -q '"UP"'; then echo " → UP ($(2))"; exit 0; fi; \
		printf "."; sleep 2; \
	done; \
	echo " → 시간 초과. 'make logs s=$(1)'로 확인하세요."; exit 1
endef

# Consul 헬스 체크 통과 대기: $(call wait_passing,서비스명)
# (게이트웨이는 passing 인스턴스로만 라우팅하므로, 첫 헬스 체크가 끝날 때까지 기다린다)
define wait_passing
	@printf "Consul $(1) 헬스 체크 대기"; \
	for i in $$(seq 1 30); do \
		if curl -fs "http://localhost:$(CONSUL_PORT)/v1/health/service/$(1)?passing" | grep -q '"ServiceID"'; then echo " → passing"; exit 0; fi; \
		printf "."; sleep 2; \
	done; \
	echo " → 시간 초과. http://localhost:$(CONSUL_PORT) 에서 확인하세요."; exit 1
endef

## Consul·DB → config-service → 각 서비스(Flyway 스키마 초기화) → gateway 기동(설정 수신, Consul 등록), 헬스 체크 통과까지 대기 → Debezium 커넥터 등록
up:
	docker compose up -d --build
	$(call wait_up,config-service,http://localhost:$(CONFIG_PORT)/actuator/health)
	$(call wait_up,member,http://localhost:$(MEMBER_PORT)/actuator/health)
	$(call wait_up,product,http://localhost:$(PRODUCT_PORT)/actuator/health)
	$(call wait_up,order,http://localhost:$(ORDER_PORT)/actuator/health)
	$(call wait_up,payment,http://localhost:$(PAYMENT_PORT)/actuator/health)
	$(call wait_up,shipping,http://localhost:$(SHIPPING_PORT)/actuator/health)
	$(call wait_up,gateway,http://localhost:$(GATEWAY_PORT)/actuator/health)
	@CONNECT_URL=http://localhost:$(CONNECT_PORT) ./debezium/register.sh # 각 서비스의 Flyway 가 outbox 를 만든 뒤 등록
	$(call wait_passing,member-service)
	$(call wait_passing,product-service)
	$(call wait_passing,order-service)
	$(call wait_passing,payment-service)
	$(call wait_passing,shipping-service)
	@echo "Consul UI: http://localhost:$(CONSUL_PORT)"
	@echo "프로파일: $(or $(SPRING_PROFILES_ACTIVE),dev)"
	@echo "Config Server: http://localhost:$(CONFIG_PORT)/member-service/$(or $(SPRING_PROFILES_ACTIVE),dev)"

## Debezium 커넥터 상태 (outbox → Kafka, products 변경 → 캐시 무효화)
connectors:
	@for c in order-outbox payment-outbox product-outbox product-cache; do \
		echo "$$c: $$(curl -s http://localhost:$(CONNECT_PORT)/connectors/$$c/status)"; \
	done

## 중앙 로그(EFK) 기동 (wikidocs 17.03): Elasticsearch + Fluent Bit + Kibana. make up 과 따로 켜고 끈다 (메모리 약 1.5GB)
up-logging:
	docker compose --profile logging up -d elasticsearch fluent-bit kibana
	@printf "Kibana 기동 대기"; \
	for i in $$(seq 1 90); do \
		if curl -fs http://localhost:$(KIBANA_PORT)/api/status | grep -q '"level":"available"'; then echo " → available"; break; fi; \
		printf "."; sleep 2; \
	done
	@KIBANA_URL=http://localhost:$(KIBANA_PORT) ./logging/setup-kibana.sh
	@echo "Elasticsearch: http://localhost:$(ELASTICSEARCH_PORT)/logs-msa-default/_count"

## 중앙 로그(EFK)만 중지 (수집한 로그는 유지, 지우려면 make clean)
down-logging:
	docker compose --profile logging stop elasticsearch fluent-bit kibana
	docker compose --profile logging rm -f elasticsearch fluent-bit kibana

## 컨테이너 중지 (DB 데이터 유지)
down:
	docker compose --profile logging down

restart: down up

## 로그 보기 (예: make logs s=gateway, 기본은 전체)
logs:
	docker compose logs -f $(s)

ps:
	docker compose ps

## 컨테이너 + DB 볼륨 삭제 (데이터 초기화)
clean:
	docker compose --profile logging down -v

## psql 접속 (예: make db s=order, 기본은 member)
db:
	docker compose exec $(or $(s),member)-db psql -U $(or $(s),member) -d $(or $(s),member)
