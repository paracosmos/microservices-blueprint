package com.matoo.core.support.telemetry

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LogSinksTest {
    @Test
    fun `default is stdout, plus otlp when an endpoint is set`() {
        assertEquals(setOf("stdout"), TelemetryAppenders.sinks("", ""))
        assertEquals(setOf("stdout", "otlp"), TelemetryAppenders.sinks("", "http://127.0.0.1:4318"))
    }

    @Test
    fun `named sinks are read as in Rust`() {
        assertEquals(setOf("stdout", "opensearch"), TelemetryAppenders.sinks(" stdout, Elasticsearch ", ""))
        assertFailsWith<IllegalArgumentException> { TelemetryAppenders.sinks("stdout,kafka", "") }
    }

    @Test
    fun `daily indices older than the retention are expired`() {
        val appender = OpenSearchAppender("https://u:p%40ss@search.example.com", "user", 3)
        val today = LocalDate.of(2026, 12, 10)

        assertEquals("logs-user-2026.12.10", appender.indexFor(today))
        assertEquals(
            listOf("logs-user-2026.12.07"),
            appender.expired(
                listOf("logs-user-2026.12.07", "logs-user-2026.12.08", "logs-user-2026.12.10", "logs-board-2026.01.01"),
                today,
            ),
        )
    }

    @Test
    fun `bulk body puts an index action before each line`() {
        val appender = OpenSearchAppender("http://localhost:9200", "board", 3)
        val body = appender.bulkBody(listOf("""{"message":"a"}"""), LocalDate.of(2026, 1, 2))

        assertEquals("{\"index\":{\"_index\":\"logs-board-2026.01.02\"}}\n{\"message\":\"a\"}\n", body)
        assertEquals("\"a\\\"b\\nc\"", OpenSearchAppender.quote("a\"b\nc"))
    }

    @Test
    fun `exporter failures do not go to Sentry`() {
        val filter = ExporterLogFilter()
        val event =
            ch.qos.logback.classic.spi
                .LoggingEvent()
        event.loggerName = "io.opentelemetry.exporter.internal.http.HttpExporter"
        assertEquals(ch.qos.logback.core.spi.FilterReply.DENY, filter.decide(event))
        event.loggerName = "com.matoo.user.Service"
        assertEquals(ch.qos.logback.core.spi.FilterReply.NEUTRAL, filter.decide(event))
    }
}
