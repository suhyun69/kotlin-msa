package com.example.order

import org.springframework.test.web.servlet.ResultActionsDsl

/**
 * suspend 컨트롤러(12.05 주문 생성)는 Spring MVC 비동기 요청으로 처리된다: 첫 응답은 '비동기 시작'일 뿐이라
 * 결과를 기다려 다시 디스패치해야 실제 상태 코드·본문을 볼 수 있다.
 * 핸들러에 닿기 전에 끝난 요청(헤더 누락 401 등)은 동기 응답이므로 그대로 둔다.
 */
fun ResultActionsDsl.awaitAsync(): ResultActionsDsl =
    if (andReturn().request.isAsyncStarted) asyncDispatch() else this
