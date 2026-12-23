package com.matoo.user.infrastructure.config

import com.matoo.core.audit.AuditPort
import com.matoo.core.audit.jpa.AuditJpa
import com.matoo.core.audit.jpa.AuditJpaRepository
import com.matoo.core.audit.jpa.AuditPersistenceAdapter
import com.matoo.core.event.EventsProperties
import com.matoo.core.event.outbox.jpa.OutboxJpa
import com.matoo.core.filter.ReactiveContextFilter
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.telemetry.TelemetryAppenders
import com.matoo.core.support.transaction.TxSupportConfig
import com.matoo.user.UserApplication
import com.matoo.user.adapter.out.persistence.user.ProjectionRuntimeHints
import jakarta.annotation.PostConstruct
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.ImportRuntimeHints
import org.springframework.data.jpa.repository.config.EnableJpaRepositories
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.security.crypto.password.PasswordEncoder
import reactor.core.publisher.Hooks

// The outbox and audit entities and repositories live in core, outside the application's package.
@Configuration
@Import(
    ReactiveContextFilter::class,
    GlobalExceptionHandler::class,
    TxSupportConfig::class,
    TelemetryAppenders::class,
)
@EnableConfigurationProperties(EventsProperties::class)
@EntityScan(basePackageClasses = [UserApplication::class, OutboxJpa::class, AuditJpa::class])
@EnableJpaRepositories(basePackageClasses = [UserApplication::class, OutboxJpa::class, AuditJpa::class])
@ImportRuntimeHints(ProjectionRuntimeHints::class)
class UserModuleConfig {
    @PostConstruct
    fun enableAutomaticContextPropagation() {
        Hooks.enableAutomaticContextPropagation()
    }

    @Bean
    fun auditPort(
        repository: AuditJpaRepository,
        jdbc: NamedParameterJdbcTemplate,
    ): AuditPort = AuditPersistenceAdapter(repository, jdbc)

    @Bean
    fun passwordEncoder(): PasswordEncoder = PasswordHashing()
}
