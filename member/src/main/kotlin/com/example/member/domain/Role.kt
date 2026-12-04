package com.example.member.domain

/** 회원 역할 (RBAC). JWT 의 'roles' 클레임에 이름 그대로 담긴다. */
enum class Role {
    USER,
    ADMIN,
}
