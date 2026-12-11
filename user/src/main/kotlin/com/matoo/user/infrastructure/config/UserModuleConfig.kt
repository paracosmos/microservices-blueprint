package com.matoo.user.infrastructure.config

import com.matoo.core.filter.ReactiveContextFilter
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.telemetry.TelemetryAppenders
import com.matoo.core.support.transaction.TxSupportConfig
import com.matoo.user.infrastructure.config.event.UserEventsProperties
import jakarta.annotation.PostConstruct
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.security.crypto.password.PasswordEncoder
import reactor.core.publisher.Hooks

@Configuration
@Import(
    ReactiveContextFilter::class,
    GlobalExceptionHandler::class,
    TxSupportConfig::class,
    TelemetryAppenders::class,
)
@EnableConfigurationProperties(UserEventsProperties::class)
class UserModuleConfig {
    @PostConstruct
    fun enableAutomaticContextPropagation() {
        Hooks.enableAutomaticContextPropagation()
    }

    @Bean
    fun passwordEncoder(): PasswordEncoder = PasswordHashing()
}
