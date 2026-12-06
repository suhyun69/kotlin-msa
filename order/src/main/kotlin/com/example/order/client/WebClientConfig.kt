package com.example.order.client

import io.netty.channel.ChannelOption
import org.springframework.beans.factory.annotation.Value
import org.springframework.cloud.client.loadbalancer.LoadBalanced
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.reactive.ReactorClientHttpConnector
import org.springframework.web.reactive.function.client.WebClient
import reactor.netty.http.client.HttpClient
import java.time.Duration

/**
 * 서비스 간 호출용 WebClient (wikidocs 12.05: Feign → WebClient)
 *
 * @LoadBalanced: http://product-service 처럼 서비스 이름으로 부르면 LoadBalancer 가 Consul 에서 인스턴스를 찾아
 * 실제 주소로 바꾼다. (Feign 의 @FeignClient(name = ...) 와 같은 역할)
 * 타임아웃은 Netty HttpClient 에 건다 (06.04 에서 Feign 에 걸었던 연결 1초·응답 2초 그대로)
 */
@Configuration
class WebClientConfig {

    @Bean
    @LoadBalanced
    fun loadBalancedWebClientBuilder(
        @Value("\${clients.connect-timeout:1s}") connectTimeout: Duration,
        @Value("\${clients.response-timeout:2s}") responseTimeout: Duration,
    ): WebClient.Builder {
        val httpClient = HttpClient.create()
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, connectTimeout.toMillis().toInt())
            .responseTimeout(responseTimeout) // 응답(헤더)이 이 시간 안에 오지 않으면 WebClientRequestException
        return WebClient.builder().clientConnector(ReactorClientHttpConnector(httpClient))
    }
}
