package com.example.member.api

import com.example.member.service.MemberService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirements
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Member", description = "회원 API")
@RestController
@RequestMapping("/api/v1/members")
class MemberController(
    private val memberService: MemberService, // 생성자 주입
) {
    @Operation(summary = "회원 가입")
    @SecurityRequirements // 인증 불필요
    @ApiResponse(responseCode = "200", description = "가입 성공")
    @ApiResponse(responseCode = "409", description = "이미 가입된 이메일")
    @PostMapping("/join")
    suspend fun join(@RequestBody request: JoinMemberRequest): MemberResponse =
        memberService.join(request)

    @Operation(summary = "로그인 (JWT 발급)")
    @SecurityRequirements // 인증 불필요
    @ApiResponse(responseCode = "200", description = "로그인 성공, accessToken 발급")
    @ApiResponse(responseCode = "401", description = "이메일 또는 비밀번호 불일치")
    @PostMapping("/login")
    suspend fun login(@RequestBody request: LoginRequest): LoginResponse =
        memberService.login(request)

    @Operation(summary = "내 정보 조회", description = "게이트웨이가 JWT 검증 후 추가한 X-Member-Id 헤더로 회원을 식별한다.")
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(responseCode = "401", description = "토큰 없음/유효하지 않음 (게이트웨이)")
    @GetMapping("/me")
    suspend fun me(
        @Parameter(hidden = true) // 클라이언트가 아닌 게이트웨이가 넣는 헤더
        @RequestHeader("X-Member-Id") memberId: Long,
    ): MemberResponse = memberService.getMember(memberId)

    @Operation(summary = "회원 조회")
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(responseCode = "401", description = "토큰 없음/유효하지 않음 (게이트웨이)")
    @ApiResponse(responseCode = "404", description = "회원 없음")
    @GetMapping("/{memberId}")
    suspend fun getMember(@PathVariable memberId: Long): MemberResponse =
        memberService.getMember(memberId)
}
