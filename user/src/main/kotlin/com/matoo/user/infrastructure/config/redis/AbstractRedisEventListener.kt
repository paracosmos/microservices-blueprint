package com.matoo.user.infrastructure.config.redis

import com.matoo.core.constant.TraceConstants
import com.matoo.core.event.dto.EventDto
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
import org.springframework.data.redis.connection.stream.Consumer
import org.springframework.data.redis.connection.stream.MapRecord
import org.springframework.data.redis.connection.stream.ReadOffset
import org.springframework.data.redis.connection.stream.StreamOffset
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
                        // 일시적 Redis 오류(연결 끊김 등)를 스트림 완료로 바꾸면 컨슈머 코루틴이 조용히 죽는다.
                        // 에러를 error 로 남기고 지수 백오프로 무한 재구독해 컨슈머를 살려둔다.
                        // (구독은 launch 된 코루틴 안에서 지연 수행되므로 컨텍스트 로드 시 즉시 연결을 시도하지 않는다 = 오프라인 테스트 안전)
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

                        ops
                            .delete(streamKey, recordId)
                            .onErrorResume { Mono.empty() }
                            .awaitSingleOrNull()
                    }
                    // 실패면 ack 안 해서 pending에 남김(재처리/리트라이 정책 가능)
                } catch (e: Exception) {
                    logger.error("Failed to handle stream message {} on {}", recordId, streamKey, e)
                    // 예외도 ack 안 하면 pending 유지
                }
            }
        }
    }

    override fun destroy() {
        consumerScope.cancel()
    }
}
