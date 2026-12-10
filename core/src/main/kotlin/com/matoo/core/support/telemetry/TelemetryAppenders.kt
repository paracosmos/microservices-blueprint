package com.matoo.core.support.telemetry

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.filter.Filter
import ch.qos.logback.core.spi.FilterReply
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
 * Sets the log sinks at startup from the Rust services' keys. `APP__TELEMETRY__LOG__SINK` names
 * any of stdout, otlp and opensearch (default: stdout, plus otlp when
 * `APP__TELEMETRY__OTLP__ENDPOINT` is set). OpenSearch needs `APP__TELEMETRY__LOG__OPENSEARCH__URL`.
 * Sentry gets ERROR events when `APP__TELEMETRY__SENTRY__DSN` is set. The checks run here, not as
 * bean conditions, because a native image fixes bean conditions at build time.
 */
class TelemetryAppenders(
    // A provider: test slices without the OpenTelemetry auto-configuration import this too.
    private val openTelemetry: ObjectProvider<OpenTelemetry>,
    @Value("\${APP__TELEMETRY__OTLP__ENDPOINT:}") private val otlpEndpoint: String,
    @Value("\${APP__TELEMETRY__SENTRY__DSN:}") private val sentryDsn: String,
    @Value("\${APP__TELEMETRY__LOG__SINK:}") private val sink: String,
    @Value("\${APP__TELEMETRY__LOG__OPENSEARCH__URL:}") private val openSearchUrl: String,
    @Value("\${APP__TELEMETRY__LOG__OPENSEARCH__RETENTION_DAYS:3}") private val retentionDays: Int,
    @Value("\${spring.application.name:app}") private val service: String,
    @Value("\${spring.profiles.active:local}") private val profile: String,
) : InitializingBean {
    override fun afterPropertiesSet() {
        val context = LoggerFactory.getILoggerFactory() as LoggerContext
        val root = context.getLogger(Logger.ROOT_LOGGER_NAME)
        val sinks = sinks(sink, otlpEndpoint)
        if ("stdout" !in sinks) root.detachAppender("CONSOLE")
        if ("opensearch" in sinks) {
            check(openSearchUrl.isNotBlank()) {
                "APP__TELEMETRY__LOG__SINK includes opensearch but APP__TELEMETRY__LOG__OPENSEARCH__URL is not set"
            }
            val appender = OpenSearchAppender(openSearchUrl, service, retentionDays)
            appender.context = context
            appender.name = "OPENSEARCH"
            appender.start()
            root.addAppender(appender)
        }
        val otel = openTelemetry.ifAvailable
        if ("otlp" in sinks && otlpEndpoint.isNotBlank() && otel != null) {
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
            // OTLP export failures (Alloy still starting, a network blip) stay in stdout only.
            appender.addFilter(ExporterLogFilter())
            appender.start()
            root.addAppender(appender)
        }
    }

    companion object {
        private val KNOWN = setOf("stdout", "otlp", "opensearch")

        /** The log sinks to use; an unknown name stops the service, as in Rust. */
        fun sinks(
            sink: String,
            otlpEndpoint: String,
        ): Set<String> {
            if (sink.isBlank()) return if (otlpEndpoint.isBlank()) setOf("stdout") else setOf("stdout", "otlp")
            val names =
                sink
                    .split(",")
                    .map { it.trim().lowercase() }
                    .filter { it.isNotEmpty() }
                    .map { if (it == "elasticsearch") "opensearch" else it }
                    .toSet()
            val unknown = names - KNOWN
            require(unknown.isEmpty()) { "unknown log sink $unknown; use stdout, otlp, opensearch" }
            require(names.isNotEmpty()) { "APP__TELEMETRY__LOG__SINK names no sink" }
            return names
        }
    }
}

/** Drops the OpenTelemetry exporter's own log events. */
class ExporterLogFilter : Filter<ILoggingEvent>() {
    override fun decide(event: ILoggingEvent): FilterReply =
        if (event.loggerName.startsWith("io.opentelemetry.exporter")) FilterReply.DENY else FilterReply.NEUTRAL
}
