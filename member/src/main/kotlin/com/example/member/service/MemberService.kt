package com.example.member.service

import com.example.member.api.JoinMemberRequest
import com.example.member.api.MemberResponse
import com.example.member.api.toEntity
import com.example.member.api.toResponse
import com.example.member.domain.MemberRepository
import jakarta.persistence.EntityNotFoundException
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class MemberService(
    private val memberRepository: MemberRepository,
) {

    @Transactional
    fun join(request: JoinMemberRequest): MemberResponse {
        if (memberRepository.findByEmail(request.email) != null) {
            throw IllegalArgumentException("이미 가입된 이메일입니다: ${request.email}")
        }
        val savedMember = memberRepository.save(request.toEntity())
        return savedMember.toResponse()
    }

    fun getMember(memberId: Long): MemberResponse {
        val member = memberRepository.findByIdOrNull(memberId)
            ?: throw EntityNotFoundException("해당 ID의 회원을 찾을 수 없습니다: $memberId")
        return member.toResponse()
    }
}
