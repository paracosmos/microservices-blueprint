package com.matoo.user.infrastructure.config.redis

import com.matoo.core.constant.TraceConstants
import com.matoo.core.event.RejectedEventException
import com.matoo.core.event.dto.EventDto
import com.matoo.core.event.dto.EventStreams
import com.matoo.user.adapter.`in`.cli.Command
import jakarta.annotation.PostConstruct
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactive.asFlow
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.DisposableBean
import org.springframework.data.redis.connection.RedisStreamCommands.TrimOptions
import org.springframework.data.redis.connection.RedisStreamCommands.XAddOptions
import org.springframework.data.redis.connection.stream.Consumer
import org.springframework.data.redis.connection.stream.MapRecord
import org.springframework.data.redis.connection.stream.ReadOffset
import org.springframework.data.redis.connection.stream.StreamOffset
import org.springframework.data.redis.connection.stream.StreamRecords
import org.springframework.data.redis.core.ReactiveRedisTemplate
import org.springframework.data.redis.stream.StreamReceiver
import reactor.core.publisher.Mono
import reactor.util.retry.Retry
import java.net.InetAddress
import java.time.Duration
import java.util.UUID

abstract class AbstractRedisEventListener<T : EventDto>(
    private val streamReceiver: StreamReceiver<String, MapRecord<String, String, String>>,
    private val redisTemplate: ReactiveRedisTemplate<String, String>,
) : DisposableBean {
    private val logger = LoggerFactory.getLogger(this::class.java)
    private val consumerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    protected abstract val streamKeys: List<String>
    protected abstract val group: String

    companion object {
        private const val MAX_BACKOFF_SECONDS = 30L
        private val deadLetterOptions =
            XAddOptions.trim(TrimOptions.maxLen(EventStreams.DEAD_LETTER_MAX_LEN).approximate())

        /** The dead-letter entry: the original event field, when present, and why it was rejected. */
        internal fun deadLetterRecord(
            streamKey: String,
            fields: Map<String, String>,
            e: RejectedEventException,
        ): MapRecord<String, String, String> {
            val entry = fields.filterKeys { it == EventStreams.FIELD } + (EventStreams.ERROR_FIELD to (e.message ?: "rejected"))
            return StreamRecords.newRecord().ofMap(entry).withStreamKey(EventStreams.deadLetter(streamKey))
        }
    }

    protected abstract suspend fun handleMessage(
        streamKey: String,
        fields: Map<String, String>,
    ): Boolean

    // Single cohesive consumer loop: group creation, resilient re-subscription, merged collection,
    // and per-message ack. The spread(merge(*flows)) and broad per-message catch (isolate one bad
    // record from killing the consumer) are intentional; splitting would obscure the flow.
    @Suppress("LongMethod", "SpreadOperator", "TooGenericExceptionCaught")
    @PostConstruct
    fun consumeStream() {
        // A one-shot command must not take stream entries it would leave pending.
        if (Command.current() != null) return
        consumerScope.launch {
            // A restarted instance must reuse its consumer name to inherit its pending entries.
            val consumerName =
                runCatching { "${InetAddress.getLocalHost().hostName}-${ProcessHandle.current().pid()}" }
                    .getOrElse { UUID.randomUUID().toString() }

            streamKeys.forEach { streamKey ->
                runCatching {
                    redisTemplate
                        .opsForStream<String, String>()
                        .createGroup(streamKey, ReadOffset.from(TraceConstants.READ_OFFSET), group)
                        .awaitSingleOrNull()
                }
            }

            val flows: List<Flow<MapRecord<String, String, String>>> =
                streamKeys.map { streamKey ->
                    streamReceiver
                        .receive(
                            Consumer.from(group, consumerName),
                            StreamOffset.create(streamKey, ReadOffset.lastConsumed()),
                        )
                        // Turning a transient Redis error (a dropped connection and so on) into stream completion silently kills the
                        // consumer coroutine.
                        // Log the error and resubscribe forever with exponential backoff to keep the consumer alive.
                        // (Subscribing is deferred inside the launched coroutine, so context loading does not connect right away = safe
                        // for offline tests)
                        .retryWhen(
                            Retry
                                .backoff(Long.MAX_VALUE, Duration.ofSeconds(1))
                                .maxBackoff(Duration.ofSeconds(MAX_BACKOFF_SECONDS))
                                .transientErrors(true)
                                .doBeforeRetry { signal ->
                                    logger.error(
                                        "Redis stream '{}' receive failed; resubscribing (retry {}).",
                                        streamKey,
                                        signal.totalRetriesInARow() + 1,
                                        signal.failure(),
                                    )
                                },
                        ).asFlow()
                }

            val ops = redisTemplate.opsForStream<String, String>()

            merge(*flows.toTypedArray()).collect { message ->
                if (!currentCoroutineContext().isActive) return@collect

                val streamKey = message.stream
                if (streamKey == null) {
                    logger.warn("Skipping record with null stream key: {}", message.id)
                    return@collect
                }
                val fields: Map<String, String> = message.value
                val recordId = message.id

                try {
                    val success = handleMessage(streamKey, fields)
                    if (success) {
                        ops
                            .acknowledge(streamKey, group, recordId)
                            .onErrorResume { Mono.empty() }
                            .awaitSingleOrNull()
                    }
                    // On failure, do not ack, so it stays pending (allows a reprocess/retry policy)
                } catch (e: RejectedEventException) {
                    // Never processable: keep it in the dead-letter stream and move on.
                    logger.error("Event {} on {} moved to the dead-letter stream", recordId, streamKey, e)
                    ops
                        .add(deadLetterRecord(streamKey, fields, e), deadLetterOptions)
                        .then(ops.acknowledge(streamKey, group, recordId))
                        .onErrorResume { Mono.empty() }
                        .awaitSingleOrNull()
                } catch (e: Exception) {
                    logger.error("Failed to handle stream message {} on {}", recordId, streamKey, e)
                    // On an exception too, do not ack, so it stays pending
                }
            }
        }
    }

    override fun destroy() {
        consumerScope.cancel()
    }
}
