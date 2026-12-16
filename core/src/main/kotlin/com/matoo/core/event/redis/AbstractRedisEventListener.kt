package com.matoo.core.event.redis

import com.matoo.core.constant.TraceConstants
import com.matoo.core.event.RejectedEventException
import com.matoo.core.event.dto.EventDto
import com.matoo.core.event.dto.EventStreams
import jakarta.annotation.PostConstruct
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.DisposableBean
import org.springframework.data.domain.Range
import org.springframework.data.redis.connection.ReactiveRedisConnection
import org.springframework.data.redis.connection.RedisStreamCommands.TrimOptions
import org.springframework.data.redis.connection.RedisStreamCommands.XAddOptions
import org.springframework.data.redis.connection.RedisStreamCommands.XClaimOptions
import org.springframework.data.redis.connection.stream.Consumer
import org.springframework.data.redis.connection.stream.MapRecord
import org.springframework.data.redis.connection.stream.ReadOffset
import org.springframework.data.redis.connection.stream.StreamOffset
import org.springframework.data.redis.connection.stream.StreamReadOptions
import org.springframework.data.redis.connection.stream.StreamRecords
import org.springframework.data.redis.core.ReactiveRedisTemplate
import java.net.InetAddress
import java.nio.ByteBuffer
import java.time.Duration
import java.util.UUID
import kotlin.time.TimeSource
import kotlin.time.toKotlinDuration

/**
 * A consumer group on Redis Streams. A handled entry is acked; a failed one stays pending and is claimed again
 * after [claimIdle], by any instance. Entries that can never be processed, or failed [maxDeliveries] times, go to `<stream>.dlq`.
 */
abstract class AbstractRedisEventListener<T : EventDto>(
    private val redisTemplate: ReactiveRedisTemplate<String, String>,
) : DisposableBean {
    private val logger = LoggerFactory.getLogger(this::class.java)
    private val consumerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val ops = redisTemplate.opsForStream<String, String>()
    protected abstract val streamKeys: List<String>
    protected abstract val group: String

    /** False leaves the consumer idle: another broker is in use, or the process runs a one-shot command. */
    protected open val enabled: Boolean = true

    /** Pending entries idle this long are claimed again. */
    protected open val claimIdle: Duration = CLAIM_IDLE

    /** The delivery that fails last: the entry then moves to the dead-letter stream. */
    protected open val maxDeliveries: Long = MAX_DELIVERIES

    private companion object {
        const val BATCH = 16L
        const val RECONNECT_DELAY_MS = 2_000L
        const val MAX_DELIVERIES = 5L
        val CLAIM_IDLE: Duration = Duration.ofMinutes(1)

        // Shorter than the client's command timeout, which also covers a blocking read.
        val MAX_BLOCK: Duration = Duration.ofSeconds(2)
        val deadLetterOptions: XAddOptions =
            XAddOptions.trim(TrimOptions.maxLen(EventStreams.DEAD_LETTER_MAX_LEN).approximate())
    }

    /** False asks for a retry, like an exception; [RejectedEventException] rules one out. */
    protected abstract suspend fun handleMessage(
        streamKey: String,
        fields: Map<String, String>,
    ): Boolean

    @PostConstruct
    fun consumeStream() {
        if (!enabled) return
        consumerScope.launch {
            val consumer = Consumer.from(group, consumerName())
            streamKeys.forEach { streamKey -> launch { consume(streamKey, consumer) } }
        }
    }

    // Unique per process; what a stopped process left pending is claimed by the others.
    private fun consumerName(): String =
        runCatching { "${InetAddress.getLocalHost().hostName}-${ProcessHandle.current().pid()}" }
            .getOrElse { UUID.randomUUID().toString() }

    private suspend fun consume(
        streamKey: String,
        consumer: Consumer,
    ) {
        while (true) {
            val failure = failureOf { withConnection { connection -> readLoop(connection, streamKey, consumer) } }
            logger.warn("Consuming {} as {} failed; reconnecting", streamKey, group, failure)
            delay(RECONNECT_DELAY_MS)
        }
    }

    // One connection for every blocking read; the template would open a new one for each.
    private suspend fun withConnection(block: suspend (ReactiveRedisConnection) -> Unit) {
        val connection = redisTemplate.connectionFactory.reactiveConnection
        try {
            block(connection)
        } finally {
            withContext(NonCancellable) { failureOf { connection.closeLater().awaitSingleOrNull() } }
        }
    }

    // Claiming and reading take turns, so this consumer never claims an entry it is still working on.
    private suspend fun readLoop(
        connection: ReactiveRedisConnection,
        streamKey: String,
        consumer: Consumer,
    ) {
        createGroup(streamKey)
        logger.info("event consumer started. stream={}, group={}, consumer={}", streamKey, group, consumer.name)
        val readNow = StreamReadOptions.empty().count(BATCH)
        val waitForNew = readNow.block(minOf(MAX_BLOCK, claimIdle))
        var nextClaim = TimeSource.Monotonic.markNow()
        while (true) {
            var moreToClaim = false
            if (nextClaim.hasPassedNow()) {
                failureOf { moreToClaim = reclaim(connection, streamKey, consumer) }
                    ?.let { logger.warn("Reclaiming pending events on {} failed", streamKey, it) }
                if (!moreToClaim) nextClaim = TimeSource.Monotonic.markNow() + claimIdle.toKotlinDuration()
            }
            connection
                .streamCommands()
                .xReadGroup(
                    consumer,
                    if (moreToClaim) readNow else waitForNew,
                    StreamOffset.create(keyOf(streamKey), ReadOffset.lastConsumed()),
                ).map { ops.deserializeRecord(it) }
                .collectList()
                .awaitSingle()
                .forEach { process(streamKey, it, deliveries = 1) }
        }
    }

    private suspend fun createGroup(streamKey: String) {
        failureOf { ops.createGroup(streamKey, ReadOffset.from(TraceConstants.READ_OFFSET), group).awaitSingleOrNull() }
            ?.let { e -> if (generateSequence(e) { it.cause }.none { "BUSYGROUP" in it.message.orEmpty() }) throw e }
    }

    /** True when a full batch was idle, so more may be waiting. */
    private suspend fun reclaim(
        connection: ReactiveRedisConnection,
        streamKey: String,
        consumer: Consumer,
    ): Boolean {
        val idle =
            connection
                .streamCommands()
                .xPending(keyOf(streamKey), group, Range.unbounded<String>(), BATCH, claimIdle)
                .awaitSingle()
                .associate { it.id to it.totalDeliveryCount }
        if (idle.isEmpty()) return false
        // An entry another instance claimed first, or one trimmed from the stream, is not returned.
        ops
            .claim(streamKey, group, consumer.name, XClaimOptions.minIdle(claimIdle).ids(idle.keys.toList()))
            .collectList()
            .awaitSingle()
            .forEach { process(streamKey, it, deliveries = idle.getValue(it.id) + 1) }
        return idle.size >= BATCH
    }

    private suspend fun process(
        streamKey: String,
        record: MapRecord<String, String, String>,
        deliveries: Long,
    ) {
        val failure = failureOf { check(handleMessage(streamKey, record.value)) { "handler asked for a retry" } }
        if (failure == null) {
            acknowledge(streamKey, record)
        } else if (failure !is RejectedEventException && deliveries < maxDeliveries) {
            logger.warn("Event {} on {} will be retried. deliveries={}", record.id, streamKey, deliveries, failure)
        } else {
            deadLetter(streamKey, record, deliveries, failure)
        }
    }

    // Acked only once it is in the dead-letter stream, so a failed write leaves it pending.
    private suspend fun deadLetter(
        streamKey: String,
        record: MapRecord<String, String, String>,
        deliveries: Long,
        cause: Throwable,
    ) {
        val entry =
            record.value.filterKeys { it == EventStreams.FIELD } +
                (EventStreams.ERROR_FIELD to (cause.message ?: cause.javaClass.simpleName))
        val dead = StreamRecords.newRecord().ofMap(entry).withStreamKey(EventStreams.deadLetter(streamKey))
        val failure = failureOf { ops.add(dead, deadLetterOptions).awaitSingle() }
        if (failure != null) {
            logger.error("Writing event {} on {} to the dead-letter stream failed", record.id, streamKey, failure)
            return
        }
        logger.error("Event {} on {} moved to the dead-letter stream. deliveries={}", record.id, streamKey, deliveries, cause)
        acknowledge(streamKey, record)
    }

    private suspend fun acknowledge(
        streamKey: String,
        record: MapRecord<String, String, String>,
    ) {
        failureOf { ops.acknowledge(streamKey, group, record.id).awaitSingle() }
            ?.let { logger.warn("Acking event {} on {} failed; it may be delivered again", record.id, streamKey, it) }
    }

    // A CancellationException of the block's own (a handler's timeout) is a failure; this consumer's stop is not.
    // An Error is one too: it would end the consumer, and then the next one that claims the entry.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun failureOf(block: suspend () -> Unit): Throwable? =
        try {
            block()
            null
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            e
        } catch (e: Throwable) {
            e
        }

    private fun keyOf(streamKey: String): ByteBuffer = ByteBuffer.wrap(streamKey.toByteArray())

    override fun destroy() {
        consumerScope.cancel()
    }
}
