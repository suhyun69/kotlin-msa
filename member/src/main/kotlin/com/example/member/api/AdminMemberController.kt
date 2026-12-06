package com.example.member.api

import com.example.member.service.MemberService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 관리자 전용 API. ADMIN 역할 검사는 게이트웨이(`/api/v1/admin` 하위 경로 → ADMIN)에서 1차로 수행한다.
 */
@Tag(name = "Admin", description = "관리자 API (ADMIN 역할 필요)")
@RestController
@RequestMapping("/api/v1/admin/members")
class AdminMemberController(
    private val memberService: MemberService,
) {
    @Operation(summary = "전체 회원 목록 조회")
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(responseCode = "401", description = "토큰 없음/유효하지 않음 (게이트웨이)")
    @ApiResponse(responseCode = "403", description = "ADMIN 역할 없음 (게이트웨이)")
    @GetMapping
    suspend fun getAllMembers(): List<AdminMemberResponse> = memberService.getAllMembers()
}
