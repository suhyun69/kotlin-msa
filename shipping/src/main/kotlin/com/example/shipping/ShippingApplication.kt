package com.example.shipping

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.data.jpa.repository.config.EnableJpaAuditing

@EnableJpaAuditing // JPA Auditing 기능 활성화 (createdAt/updatedAt 자동 주입)
@SpringBootApplication
class ShippingApplication

fun main(args: Array<String>) {
	runApplication<ShippingApplication>(*args)
}
