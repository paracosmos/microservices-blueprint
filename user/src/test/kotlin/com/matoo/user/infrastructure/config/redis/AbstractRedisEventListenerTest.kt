package com.matoo.user.infrastructure.config.redis

import com.matoo.core.event.RejectedEventException
import com.matoo.core.event.dto.EventStreams
import com.matoo.core.event.dto.UserEventDto
import kotlinx.coroutines.delay
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.springframework.data.domain.Range
import org.springframework.data.redis.connection.RedisStandaloneConfiguration
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.connection.stream.MapRecord
import org.springframework.data.redis.connection.stream.StreamRecords
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import org.springframework.data.redis.stream.StreamReceiver
import java.net.URI
import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals

/** Runs against a real Redis only when TEST_REDIS_URL is set. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AbstractRedisEventListenerTest {
    private var factory: LettuceConnectionFactory? = null
    private lateinit var redis: ReactiveStringRedisTemplate

    @BeforeAll
    fun connect() {
        val url = System.getenv("TEST_REDIS_URL") ?: return
        val uri = URI(url)
        factory = LettuceConnectionFactory(RedisStandaloneConfiguration(uri.host, uri.port)).also { it.afterPropertiesSet() }
        redis = ReactiveStringRedisTemplate(checkNotNull(factory))
    }

    @AfterAll
    fun close() {
        factory?.destroy()
    }

    private class Listener(
        receiver: StreamReceiver<String, MapRecord<String, String, String>>,
        redis: ReactiveStringRedisTemplate,
        stream: String,
    ) : AbstractRedisEventListener<UserEventDto>(receiver, redis) {
        override val streamKeys = listOf(stream)
        override val group = GROUP

        override suspend fun handleMessage(
            streamKey: String,
            fields: Map<String, String>,
        ): Boolean = if (fields[EventStreams.FIELD] == "ok") true else throw RejectedEventException("no eventType")
    }

    @Test
    fun `acks a handled event, keeps it in the stream, and dead-letters a rejected one`(): Unit =
        runBlocking {
            assumeTrue(factory != null, "TEST_REDIS_URL not set")
            val stream = "test.${UUID.randomUUID()}"
            val dlq = EventStreams.deadLetter(stream)
            val ops = redis.opsForStream<String, String>()
            ops.add(StreamRecords.newRecord().ofMap(mapOf(EventStreams.FIELD to "ok")).withStreamKey(stream)).awaitSingle()
            ops
                .add(StreamRecords.newRecord().ofMap(mapOf(EventStreams.FIELD to "bad", "extra" to "x")).withStreamKey(stream))
                .awaitSingle()
            val options =
                StreamReceiver.StreamReceiverOptions
                    .builder()
                    .pollTimeout(Duration.ofMillis(POLL_MILLIS))
                    .build()
            val listener = Listener(StreamReceiver.create(checkNotNull(factory), options), redis, stream)

            listener.consumeStream()
            try {
                withTimeout(TIMEOUT_MILLIS) {
                    while (!settled(stream, dlq)) delay(POLL_MILLIS)
                }
            } finally {
                listener.destroy()
            }

            val dead =
                ops
                    .range(dlq, Range.unbounded())
                    .collectList()
                    .awaitSingle()
                    .single()
                    .value
            assertEquals(mapOf(EventStreams.FIELD to "bad", EventStreams.ERROR_FIELD to "no eventType"), dead)
            assertEquals(2L, ops.size(stream).awaitSingle())
            redis.delete(stream, dlq).awaitSingle()
        }

    private suspend fun settled(
        stream: String,
        dlq: String,
    ): Boolean {
        val ops = redis.opsForStream<String, String>()
        val pending = runCatching { ops.pending(stream, GROUP).awaitSingle().totalPendingMessages }.getOrDefault(-1L)
        return pending == 0L && ops.size(dlq).awaitSingle() == 1L
    }

    private companion object {
        const val GROUP = "test-group"
        const val POLL_MILLIS = 100L
        const val TIMEOUT_MILLIS = 10_000L
    }
}
