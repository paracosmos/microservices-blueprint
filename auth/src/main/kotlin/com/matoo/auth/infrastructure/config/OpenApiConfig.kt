package com.matoo.auth.infrastructure.config

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiConfig {

    @Bean
    fun authOpenAPI(): OpenAPI {
        val bearerSchemeName = "bearerAuth"
        return OpenAPI()
            .info(
                Info()
                    .title("Auth Service API")
                    .version("v1")
                    .description("matoo-api 인증 서비스. 로컬 로그인 및 OAuth 로그인 엔드포인트를 제공한다.")
            )
            .components(
                Components().addSecuritySchemes(
                    bearerSchemeName,
                    SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                )
            )
    }
}
