package com.example.product

import org.springframework.beans.factory.SmartInitializingSingleton
import org.testcontainers.containers.GenericContainer
import org.testcontainers.postgresql.PostgreSQLContainer
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/**
 * 테스트용 Debezium 커넥터 등록: 저장소의 실제 설정(debezium/connectors/product-*.json)을 DB 접속 정보만 바꿔 등록한다.
 * product-outbox(이벤트 발행, 11.04), product-cache(products 변경 → 캐시 무효화, 13.05)
 * 모든 Bean 이 만들어진 뒤(= Flyway 가 outbox 테이블을 만든 뒤) 등록하고, 커넥터·태스크가 RUNNING 이 될 때까지 기다린다.
 */
class DebeziumOutboxConnector(
    private val connect: GenericContainer<*>,
    private val postgres: PostgreSQLContainer,
) : SmartInitializingSingleton {

    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()

    override fun afterSingletonsInstantiated() = NAMES.forEach(::register)

    private fun register(name: String) {
        val config = json.readTree(File("../debezium/connectors/$name.json")) as ObjectNode
        config.put("database.hostname", DB_ALIAS)
        config.put("database.port", "5432")
        config.put("database.user", postgres.username)
        config.put("database.password", postgres.password)
        config.put("database.dbname", postgres.databaseName)

        val base = "http://${connect.host}:${connect.getMappedPort(8083)}/connectors/$name"
        val put = HttpRequest.newBuilder(URI("$base/config"))
            .header("Content-Type", "application/json")
            .PUT(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(config)))
            .build()
        val response = http.send(put, HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() in 200..201) { "커넥터 등록 실패: ${response.body()}" }

        val deadline = System.currentTimeMillis() + 60_000
        while (System.currentTimeMillis() < deadline) {
            val status = http.send(HttpRequest.newBuilder(URI("$base/status")).build(), HttpResponse.BodyHandlers.ofString())
            if (status.statusCode() == 200) {
                val node = json.readTree(status.body())
                val tasks = node["tasks"]
                if (node["connector"]["state"].asString() == "RUNNING" && tasks.size() > 0 && tasks.all { it["state"].asString() == "RUNNING" }) return
                check(tasks.none { it["state"].asString() == "FAILED" }) { "커넥터 태스크 실패: ${status.body()}" }
            }
            Thread.sleep(300)
        }
        error("커넥터 $name 가 RUNNING 이 되지 않음")
    }

    companion object {
        val NAMES = listOf("product-outbox", "product-cache")
        const val DB_ALIAS = "db"
    }
}
