package com.matoo.board.infrastructure.config

import com.matoo.core.filter.ReactiveContextFilter
import com.matoo.core.support.client.WebClientProfileConfig
import com.matoo.core.support.client.WebClientRootConfig
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.telemetry.TelemetryAppenders
import com.matoo.core.support.transaction.TxSupportConfig
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import

@Configuration
@Import(
    ReactiveContextFilter::class,
    WebClientRootConfig::class,
    WebClientProfileConfig::class,
    GlobalExceptionHandler::class,
    TxSupportConfig::class,
    TelemetryAppenders::class,
)
@EnableConfigurationProperties(OutboxProperties::class)
class BoardModuleConfig
