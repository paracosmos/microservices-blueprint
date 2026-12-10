package com.matoo.auth.infrastructure.config

import com.matoo.auth.domain.service.AuthDomainService
import com.matoo.core.filter.ReactiveContextFilter
import com.matoo.core.support.client.WebClientProfileConfig
import com.matoo.core.support.client.WebClientRootConfig
import com.matoo.core.support.exception.GlobalExceptionHandler
import jakarta.annotation.PostConstruct
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import reactor.core.publisher.Hooks

/**
 * Shared setup of the auth module. The user service picks the whole module up
 * by scanning com.matoo.auth (UserApplication); dropping that package from the
 * scan detaches auth.
 */
@Configuration
@EnableConfigurationProperties(AuthProperties::class)
@Import(
    ReactiveContextFilter::class,
    WebClientRootConfig::class,
    WebClientProfileConfig::class,
    GlobalExceptionHandler::class,
)
class AuthModuleConfig {
    @PostConstruct
    fun enableAutomaticContextPropagation() {
        Hooks.enableAutomaticContextPropagation()
    }

    @Bean
    fun authDomainService(): AuthDomainService = AuthDomainService()
}
