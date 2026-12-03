package com.example.member.api

import com.example.member.service.MemberService
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/members")
class MemberController(
    private val memberService: MemberService, // 생성자 주입
) {
    @PostMapping("/join")
    fun join(@RequestBody request: JoinMemberRequest): MemberResponse =
        memberService.join(request)

    @GetMapping("/{memberId}")
    fun getMember(@PathVariable memberId: Long): MemberResponse =
        memberService.getMember(memberId)
}
