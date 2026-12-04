package io.kotest.provided

import io.kotest.core.config.AbstractProjectConfig
import io.kotest.core.extensions.Extension
import io.kotest.extensions.spring.SpringExtension

/**
 * Kotest 전역 설정 (Kotest는 io.kotest.provided.ProjectConfig 를 자동 탐색).
 * SpringExtension 은 스펙 생성자에 스프링 빈을 주입하므로 프로젝트 레벨에 등록해야 한다.
 */
class ProjectConfig : AbstractProjectConfig() {
    override val extensions: List<Extension> = listOf(SpringExtension())
}
