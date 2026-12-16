package com.matoo.board.infrastructure.config

import com.matoo.board.BoardApplication
import com.matoo.core.event.EventsProperties
import com.matoo.core.event.outbox.jpa.OutboxJpa
import com.matoo.core.filter.ReactiveContextFilter
import com.matoo.core.support.client.WebClientProfileConfig
import com.matoo.core.support.client.WebClientRootConfig
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.telemetry.TelemetryAppenders
import com.matoo.core.support.transaction.TxSupportConfig
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.data.jpa.repository.config.EnableJpaRepositories

@Configuration
@Import(
    ReactiveContextFilter::class,
    WebClientRootConfig::class,
    WebClientProfileConfig::class,
    GlobalExceptionHandler::class,
    TxSupportConfig::class,
    TelemetryAppenders::class,
)
@EnableConfigurationProperties(EventsProperties::class)
// The outbox entity and repository live in core, outside the application's package.
@EntityScan(basePackageClasses = [BoardApplication::class, OutboxJpa::class])
@EnableJpaRepositories(basePackageClasses = [BoardApplication::class, OutboxJpa::class])
class BoardModuleConfig
