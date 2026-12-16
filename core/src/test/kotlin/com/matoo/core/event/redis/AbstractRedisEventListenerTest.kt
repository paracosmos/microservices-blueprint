package com.matoo.core.event.redis

import com.matoo.core.event.RejectedEventException
import com.matoo.core.event.dto.EventStreams
import com.matoo.core.event.dto.UserEventDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.springframework.data.domain.Range
import org.springframework.data.redis.connection.RedisStandaloneConfiguration
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.connection.stream.Consumer
import org.springframework.data.redis.connection.stream.ReadOffset
import org.springframework.data.redis.connection.stream.StreamOffset
import org.springframework.data.redis.connection.stream.StreamRecords
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import java.net.URI
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals

/** Runs against a real Redis only when TEST_REDIS_URL is set. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AbstractRedisEventListenerTest {
    private var factory: LettuceConnectionFactory? = null
    private lateinit var redis: ReactiveStringRedisTemplate
    private lateinit var stream: String
    private val dlq get() = EventStreams.deadLetter(stream)
    private val ops get() = redis.opsForStream<String, String>()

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

    @BeforeEach
    fun newStream() {
        assumeTrue(factory != null, "TEST_REDIS_URL not set")
        stream = "test.${UUID.randomUUID()}"
    }

    @AfterEach
    fun deleteStreams() {
        if (factory != null) redis.delete(stream, dlq).block()
    }

    /** Records every event field it is given, then answers with [handle]. */
    private class Listener(
        redis: ReactiveStringRedisTemplate,
        stream: String,
        override val claimIdle: Duration = Duration.ofMillis(CLAIM_IDLE_MILLIS),
        override val maxDeliveries: Long = 2,
        private val handle: suspend (String?) -> Boolean,
    ) : AbstractRedisEventListener<UserEventDto>(redis) {
        override val streamKeys = listOf(stream)
        override val group = GROUP
        val calls = CopyOnWriteArrayList<String>()

        override suspend fun handleMessage(
            streamKey: String,
            fields: Map<String, String>,
        ): Boolean {
            calls += fields[EventStreams.FIELD].orEmpty()
            return handle(fields[EventStreams.FIELD])
        }
    }

    private suspend fun publish(vararg fields: Pair<String, String>) {
        ops.add(StreamRecords.newRecord().ofMap(mapOf(*fields)).withStreamKey(stream)).awaitSingle()
    }

    private suspend fun publish(event: String) = publish(EventStreams.FIELD to event)

    /** Entries of the group not acked yet; -1 while there is no group. */
    private suspend fun pending(): Long = runCatching { ops.pending(stream, GROUP).awaitSingle().totalPendingMessages }.getOrDefault(-1L)

    private suspend fun dead(): List<Map<String, String>> =
        ops
            .range(dlq, Range.unbounded())
            .collectList()
            .awaitSingle()
            .map { it.value }

    private suspend fun until(condition: suspend () -> Boolean) =
        withTimeout(TIMEOUT_MILLIS) {
            while (!condition()) delay(POLL_MILLIS)
        }

    private fun consuming(
        listener: Listener,
        test: suspend () -> Unit,
    ) = runBlocking {
        listener.consumeStream()
        try {
            test()
        } finally {
            listener.destroy()
        }
    }

    @Test
    fun `acks a handled event, keeps it in the stream, and dead-letters a rejected one at once`() {
        val listener = Listener(redis, stream) { if (it == "ok") true else throw RejectedEventException("no eventType") }

        consuming(listener) {
            publish("ok")
            publish(EventStreams.FIELD to "bad", "extra" to "x")
            until { pending() == 0L && dead().isNotEmpty() }

            assertEquals(listOf(mapOf(EventStreams.FIELD to "bad", EventStreams.ERROR_FIELD to "no eventType")), dead())
            assertEquals(listOf("ok", "bad"), listener.calls)
            assertEquals(2L, ops.size(stream).awaitSingle())
        }
    }

    @Test
    fun `retries a failed event and dead-letters it after the last delivery`() {
        val listener = Listener(redis, stream) { error("db down") }

        consuming(listener) {
            publish("e")
            until { pending() == 0L && dead().isNotEmpty() }
            delay(CLAIM_IDLE_MILLIS * 3)

            assertEquals(listOf("e", "e"), listener.calls)
            assertEquals(listOf(mapOf(EventStreams.FIELD to "e", EventStreams.ERROR_FIELD to "db down")), dead())
        }
    }

    @Test
    fun `a retry that succeeds is acked`() {
        var attempts = 0
        val listener = Listener(redis, stream) { ++attempts == 2 }

        consuming(listener) {
            publish("e")
            until { listener.calls.size == 2 && pending() == 0L }

            assertEquals(emptyList(), dead())
        }
    }

    @Test
    fun `claims what a stopped consumer left pending`() {
        val listener = Listener(redis, stream) { true }
        runBlocking {
            publish("left")
            ops.createGroup(stream, ReadOffset.from("0-0"), GROUP).awaitSingle()
            ops.read(Consumer.from(GROUP, "stopped"), StreamOffset.create(stream, ReadOffset.lastConsumed())).collectList().awaitSingle()
            assertEquals(1L, pending())
        }

        consuming(listener) {
            until { pending() == 0L }

            assertEquals(listOf("left"), listener.calls)
        }
    }

    @Test
    fun `an event stays pending while the dead-letter stream cannot be written`() {
        val listener = Listener(redis, stream) { throw RejectedEventException("bad") }

        consuming(listener) {
            redis.opsForValue().set(dlq, "not a stream").awaitSingle()
            publish("e")
            until { listener.calls.size >= 2 }
            assertEquals(1L, pending())

            redis.delete(dlq).awaitSingle()
            until { pending() == 0L }
            assertEquals(1, dead().size)
        }
    }

    @Test
    fun `stopping during the last delivery leaves the event pending`() {
        val started = CompletableDeferred<Unit>()
        val listener =
            Listener(redis, stream, maxDeliveries = 1) {
                started.complete(Unit)
                awaitCancellation()
            }

        consuming(listener) {
            publish("e")
            withTimeout(TIMEOUT_MILLIS) { started.await() }
            listener.destroy()
            delay(CLAIM_IDLE_MILLIS)

            assertEquals(1L, pending())
            assertEquals(emptyList(), dead())
        }
    }

    @Test
    fun `a handler's own timeout is a failure, not a stop`() {
        val listener =
            Listener(redis, stream, maxDeliveries = 1) {
                if (it == "slow") withTimeout(POLL_MILLIS) { awaitCancellation() } else true
            }

        consuming(listener) {
            publish("slow")
            publish("next")
            until { listener.calls.size == 2 && pending() == 0L }

            assertEquals("slow", dead().single()[EventStreams.FIELD])
        }
    }

    @Test
    fun `an Error from a handler is a failure and does not stop the consumer`() {
        val listener =
            Listener(redis, stream) {
                if (it == "broken") throw NoClassDefFoundError("missing") else true
            }

        consuming(listener) {
            publish("broken")
            publish("next")
            until { pending() == 0L && dead().isNotEmpty() }

            assertEquals(listOf("broken", "next", "broken"), listener.calls)
            assertEquals("missing", dead().single()[EventStreams.ERROR_FIELD])
        }
    }

    @Test
    fun `every failed event gets its retry before any gets another`() {
        val events = (1..40).map { "e$it" }
        val listener = Listener(redis, stream, claimIdle = Duration.ofSeconds(1), maxDeliveries = 10) { false }

        runBlocking { events.forEach { publish(it) } }
        consuming(listener) {
            until { listener.calls.size >= events.size * 2 }

            assertEquals(events + events, listener.calls.take(events.size * 2))
        }
    }

    @Test
    fun `a batch slower than the claim idle time is handled once`() {
        val events = (1..4).map { "e$it" }
        val listener =
            Listener(redis, stream) {
                delay(CLAIM_IDLE_MILLIS)
                true
            }

        runBlocking { events.forEach { publish(it) } }
        consuming(listener) {
            until { listener.calls.size >= events.size && pending() == 0L }
            delay(CLAIM_IDLE_MILLIS * 2)

            assertEquals(events, listener.calls)
            assertEquals(emptyList(), dead())
        }
    }

    @Test
    fun `recreates the group when the stream is deleted while running`() {
        val listener = Listener(redis, stream) { true }

        consuming(listener) {
            publish("before")
            until { listener.calls.size == 1 && pending() == 0L }
            redis.delete(stream).awaitSingle()
            publish("after")
            until { listener.calls.size == 2 && pending() == 0L }

            assertEquals(listOf("before", "after"), listener.calls)
        }
    }

    private companion object {
        const val GROUP = "test-group"
        const val POLL_MILLIS = 50L
        const val CLAIM_IDLE_MILLIS = 300L
        const val TIMEOUT_MILLIS = 10_000L
    }
}
