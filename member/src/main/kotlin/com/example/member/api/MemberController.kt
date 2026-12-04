package com.example.member.api

import com.example.member.service.MemberService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Member", description = "회원 API")
@RestController
@RequestMapping("/api/v1/members")
class MemberController(
    private val memberService: MemberService, // 생성자 주입
) {
    @Operation(summary = "회원 가입")
    @ApiResponse(responseCode = "200", description = "가입 성공")
    @ApiResponse(responseCode = "409", description = "이미 가입된 이메일")
    @PostMapping("/join")
    fun join(@RequestBody request: JoinMemberRequest): MemberResponse =
        memberService.join(request)

    @Operation(summary = "회원 조회")
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(responseCode = "404", description = "회원 없음")
    @GetMapping("/{memberId}")
    fun getMember(@PathVariable memberId: Long): MemberResponse =
        memberService.getMember(memberId)
}
