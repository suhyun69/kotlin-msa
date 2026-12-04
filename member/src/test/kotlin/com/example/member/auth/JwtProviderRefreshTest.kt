package com.example.member.auth

import com.example.member.TestcontainersConfiguration
import com.example.member.api.LoginRequest
import com.example.member.api.JoinMemberRequest
import com.example.member.service.MemberService
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.cloud.context.environment.EnvironmentChangeEvent
import org.springframework.cloud.context.scope.refresh.RefreshScope
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.annotation.Import
import org.springframework.core.env.MapPropertySource

/**
 * 동적 리프레시 테스트: jwt.expiration 을 바꾸고 리프레시하면 재시작 없이 새 만료 시간으로 토큰을 발급하는지 검증한다.
 * (/actuator/refresh 가 하는 일 중 Config Server 재조회 대신 Environment 에 직접 값을 넣는다)
 * Environment 를 바꾸므로 다른 테스트와 컨텍스트를 공유하지 않도록 고유 속성을 준다.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest(properties = ["test.isolated-context=jwt-refresh"])
class JwtProviderRefreshTest(
    private val context: ConfigurableApplicationContext,
    private val refreshScope: RefreshScope,
    private val memberService: MemberService,
) : DescribeSpec({

    describe("jwt.expiration (@RefreshScope)") {
        it("PT1H → PT2H 로 바꾸고 리프레시하면 로그인 응답의 expiresIn 이 3600 → 7200 으로 바뀐다") {
            memberService.join(JoinMemberRequest("refresh@email.com", "Refresh", "Seoul", "password1"))
            val login = LoginRequest("refresh@email.com", "password1")

            memberService.login(login).expiresIn shouldBe 3600L

            val changed = mapOf("jwt.expiration" to "PT2H")
            context.environment.propertySources.addFirst(MapPropertySource("refresh-test-override", changed))
            context.publishEvent(EnvironmentChangeEvent(context, changed.keys))
            refreshScope.refreshAll()

            // MemberService(일반 싱글턴)는 그대로지만, 주입된 JwtProvider 프록시가 새 설정으로 다시 생성된다
            memberService.login(login).expiresIn shouldBe 7200L
        }
    }
})
