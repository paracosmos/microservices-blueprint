package com.matoo.board.infrastructure.config

import com.matoo.board.BoardApplication
import com.matoo.core.audit.AuditPort
import com.matoo.core.audit.jpa.AuditJpa
import com.matoo.core.audit.jpa.AuditJpaRepository
import com.matoo.core.audit.jpa.AuditPersistenceAdapter
import com.matoo.core.event.EventsProperties
import com.matoo.core.event.outbox.jpa.OutboxJpa
import com.matoo.core.filter.ReactiveContextFilter
import com.matoo.core.storage.StorageConfig
import com.matoo.core.support.client.WebClientProfileConfig
import com.matoo.core.support.client.WebClientRootConfig
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.telemetry.TelemetryAppenders
import com.matoo.core.support.transaction.TxSupportConfig
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.data.jpa.repository.config.EnableJpaRepositories
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate

// The outbox and audit entities and repositories live in core, outside the application's package.
@Configuration
@Import(
    ReactiveContextFilter::class,
    WebClientRootConfig::class,
    WebClientProfileConfig::class,
    GlobalExceptionHandler::class,
    StorageConfig::class,
    TxSupportConfig::class,
    TelemetryAppenders::class,
)
@EnableConfigurationProperties(EventsProperties::class)
@EntityScan(basePackageClasses = [BoardApplication::class, OutboxJpa::class, AuditJpa::class])
@EnableJpaRepositories(basePackageClasses = [BoardApplication::class, OutboxJpa::class, AuditJpa::class])
class BoardModuleConfig {
    @Bean
    fun auditPort(
        repository: AuditJpaRepository,
        jdbc: NamedParameterJdbcTemplate,
    ): AuditPort = AuditPersistenceAdapter(repository, jdbc)
}
