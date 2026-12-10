package com.matoo.core.support.telemetry

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.LoggerContext
import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender
import io.sentry.SentryOptions
import io.sentry.logback.SentryAppender
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.InitializingBean
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value

/**
 * Attaches log appenders to the root logger at startup: OTLP (Grafana Cloud) when
 * `APP__TELEMETRY__OTLP__ENDPOINT` is set, Sentry (ERROR events) when `APP__TELEMETRY__SENTRY__DSN`
 * is set. The keys are the Rust services' names. The checks run here, not as bean conditions,
 * because a native image fixes bean conditions at build time.
 */
class TelemetryAppenders(
    // A provider: test slices without the OpenTelemetry auto-configuration import this too.
    private val openTelemetry: ObjectProvider<OpenTelemetry>,
    @Value("\${APP__TELEMETRY__OTLP__ENDPOINT:}") private val otlpEndpoint: String,
    @Value("\${APP__TELEMETRY__SENTRY__DSN:}") private val sentryDsn: String,
    @Value("\${spring.profiles.active:local}") private val profile: String,
) : InitializingBean {
    override fun afterPropertiesSet() {
        val context = LoggerFactory.getILoggerFactory() as LoggerContext
        val root = context.getLogger(Logger.ROOT_LOGGER_NAME)
        val otel = openTelemetry.ifAvailable
        if (otlpEndpoint.isNotBlank() && otel != null) {
            val appender = OpenTelemetryAppender()
            appender.context = context
            appender.name = "OTLP"
            appender.setOpenTelemetry(otel)
            appender.start()
            root.addAppender(appender)
        }
        if (sentryDsn.isNotBlank()) {
            val options = SentryOptions()
            options.dsn = sentryDsn
            options.environment = profile
            val appender = SentryAppender()
            appender.context = context
            appender.name = "SENTRY"
            appender.setOptions(options)
            appender.setMinimumEventLevel(Level.ERROR)
            appender.start()
            root.addAppender(appender)
        }
    }
}
