package com.matoo.core.support.telemetry

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.AppenderBase
import java.net.URI
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Ships log events to OpenSearch (or Elasticsearch) with the `_bulk` API, as the Rust services do
 * (crates/core/src/telemetry/opensearch.rs): one index per service and UTC day
 * (`logs-<service>-yyyy.MM.dd`), batches of up to 500 lines or every 2 s, and indices older than
 * the retention deleted once a day. A full buffer drops lines instead of blocking the caller.
 * Credentials in the URL go in the Authorization header, never in a logged URL.
 */
class OpenSearchAppender(
    url: String,
    private val service: String,
    private val retentionDays: Int,
) : AppenderBase<ILoggingEvent>() {
    private val base: URI
    private val authorization: String?
    private val indexBase = "logs-$service"
    private val queue = ArrayBlockingQueue<String>(BUFFER_CAPACITY)
    private val dropped = AtomicLong()
    private val http = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build()

    @Volatile private var running = false
    private var shipper: Thread? = null

    init {
        val parsed = URI(url)
        authorization =
            parsed.rawUserInfo?.let { info ->
                val (user, password) = info.split(":", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                val plain = "${decode(user)}:${decode(password)}"
                "Basic " + Base64.getEncoder().encodeToString(plain.toByteArray())
            }
        val path = parsed.rawPath.orEmpty().let { if (it.endsWith("/")) it else "$it/" }
        base = URI(parsed.scheme, null, parsed.host, parsed.port, path, null, null)
    }

    override fun start() {
        running = true
        shipper = Thread(::run, "opensearch-log-shipper").apply { isDaemon = true }.also { it.start() }
        super.start()
    }

    override fun stop() {
        running = false
        shipper?.join(SHUTDOWN_TIMEOUT.toMillis())
        super.stop()
    }

    override fun append(event: ILoggingEvent) {
        if (!queue.offer(toJson(event))) dropped.incrementAndGet()
    }

    private fun run() {
        var nextRetention = Instant.now()
        val batch = ArrayList<String>(BATCH_SIZE)
        while (running || queue.isNotEmpty()) {
            if (Instant.now() >= nextRetention) {
                deleteExpired(LocalDate.now(ZoneOffset.UTC))
                nextRetention = Instant.now().plus(RETENTION_EVERY)
            }
            queue.poll(FLUSH_INTERVAL.toMillis(), TimeUnit.MILLISECONDS)?.let { batch.add(it) }
            queue.drainTo(batch, BATCH_SIZE - batch.size)
            val flushNow = batch.size >= BATCH_SIZE || queue.isEmpty() || !running
            if (batch.isNotEmpty() && flushNow) {
                send(bulkBody(batch, LocalDate.now(ZoneOffset.UTC)))
                batch.clear()
            }
        }
    }

    /** NDJSON for `_bulk`: an index action before each line. */
    fun bulkBody(
        lines: List<String>,
        day: LocalDate,
    ): String {
        val action = """{"index":{"_index":"${indexFor(day)}"}}"""
        return buildString { lines.forEach { append(action).append('\n').append(it).append('\n') } }
    }

    fun indexFor(day: LocalDate): String = "$indexBase-${day.format(DAY)}"

    /** Indices of this service older than the retention, oldest kept being today - (days - 1). */
    fun expired(
        indices: List<String>,
        today: LocalDate,
    ): List<String> {
        if (retentionDays <= 0) return emptyList()
        val oldestKept = today.minusDays(retentionDays - 1L)
        return indices.filter { name ->
            val suffix = name.removePrefix("$indexBase-").takeIf { name.startsWith("$indexBase-") }
            val day = suffix?.let { runCatching { LocalDate.parse(it, DAY) }.getOrNull() }
            day != null && day < oldestKept
        }
    }

    // A failed shipment is reported on stderr, not logged: logging it would loop back here.
    @Suppress("TooGenericExceptionCaught")
    private fun send(body: String) {
        repeat(MAX_ATTEMPTS) { attempt ->
            try {
                val status = request("_bulk", "POST", body).statusCode()
                if (status in OK_RANGE) return
                if (status in CLIENT_ERROR_RANGE) {
                    System.err.println("telemetry: OpenSearch bulk rejected: HTTP $status")
                    return
                }
            } catch (e: Exception) {
                if (attempt == MAX_ATTEMPTS - 1) System.err.println("telemetry: OpenSearch bulk failed: ${e.message}")
            }
            Thread.sleep(RETRY_BACKOFF.toMillis() * (attempt + 1))
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun deleteExpired(today: LocalDate) {
        try {
            val res = request("_cat/indices/$indexBase-*?format=json&h=index", "GET", null)
            if (res.statusCode() !in OK_RANGE) return
            val names = INDEX_NAME.findAll(res.body()).map { it.groupValues[1] }.toList()
            expired(names, today).forEach { request(it, "DELETE", null) }
        } catch (e: Exception) {
            System.err.println("telemetry: OpenSearch retention failed: ${e.message}")
        }
    }

    private fun request(
        path: String,
        method: String,
        body: String?,
    ): HttpResponse<String> {
        val builder =
            HttpRequest
                .newBuilder(base.resolve(path))
                .timeout(REQUEST_TIMEOUT)
                .method(
                    method,
                    body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody(),
                )
        if (body != null) builder.header("Content-Type", "application/x-ndjson")
        authorization?.let { builder.header("Authorization", it) }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun toJson(event: ILoggingEvent): String =
        buildString {
            append("{\"service\":").append(quote(service))
            append(",\"@timestamp\":").append(quote(Instant.ofEpochMilli(event.timeStamp).toString()))
            append(",\"level\":").append(quote(event.level.toString()))
            append(",\"logger\":").append(quote(event.loggerName))
            append(",\"thread\":").append(quote(event.threadName))
            append(",\"message\":").append(quote(event.formattedMessage ?: ""))
            event.mdcPropertyMap["traceId"]?.let { append(",\"trace_id\":").append(quote(it)) }
            event.throwableProxy?.let { append(",\"error\":").append(quote("${it.className}: ${it.message}")) }
            append('}')
        }

    companion object {
        private const val BATCH_SIZE = 500
        private const val BUFFER_CAPACITY = 10_000
        private const val MAX_ATTEMPTS = 3
        private val OK_RANGE = 200..299
        private val CLIENT_ERROR_RANGE = 400..499
        private val FLUSH_INTERVAL = Duration.ofSeconds(2)
        private val REQUEST_TIMEOUT = Duration.ofSeconds(10)
        private val SHUTDOWN_TIMEOUT = Duration.ofSeconds(5)
        private val RETRY_BACKOFF = Duration.ofMillis(500)
        private val RETENTION_EVERY = Duration.ofDays(1)
        private val DAY = DateTimeFormatter.ofPattern("yyyy.MM.dd")
        private val INDEX_NAME = Regex("\"index\"\\s*:\\s*\"([^\"]+)\"")

        private fun decode(value: String) = URLDecoder.decode(value, StandardCharsets.UTF_8)

        fun quote(value: String): String =
            buildString {
                append('"')
                for (c in value) {
                    when {
                        c == '"' -> append("\\\"")
                        c == '\\' -> append("\\\\")
                        c == '\n' -> append("\\n")
                        c == '\r' -> append("\\r")
                        c == '\t' -> append("\\t")
                        c < ' ' -> append("\\u%04x".format(java.util.Locale.ROOT, c.code))
                        else -> append(c)
                    }
                }
                append('"')
            }
    }
}
