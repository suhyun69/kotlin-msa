package com.example.order

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.data.jpa.repository.config.EnableJpaAuditing

@EnableJpaAuditing // JPA Auditing 기능 활성화 (createdAt/updatedAt 자동 주입)
@EnableFeignClients // @FeignClient 인터페이스를 찾아 구현체(HTTP 클라이언트)를 자동 생성
@SpringBootApplication
class OrderApplication

fun main(args: Array<String>) {
	runApplication<OrderApplication>(*args)
}
