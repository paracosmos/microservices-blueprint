package com.matoo.board.infrastructure.config

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiConfig {

    companion object {
        const val BEARER_AUTH = "bearerAuth"
    }

    // JWT Bearer 스킴만 컴포넌트로 등록하고, 실제 인증 요구는 각 핸들러의 @SecurityRequirement 로 지정한다.
    // (전역 SecurityRequirement 를 걸면 공개 엔드포인트에도 잠금이 표시되므로 걸지 않는다.)
    @Bean
    fun openAPI(): OpenAPI =
        OpenAPI()
            .info(
                Info()
                    .title("Board API")
                    .description("게시판 서비스 API 문서")
                    .version("v1")
            )
            .components(
                Components().addSecuritySchemes(
                    BEARER_AUTH,
                    SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                )
            )
}
