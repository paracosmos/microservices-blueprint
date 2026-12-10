package com.matoo.board.adapter.out.event

import com.matoo.board.adapter.out.event.redis.RedisEventPublisher
import com.matoo.board.infrastructure.config.OutboxProperties
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.springframework.data.domain.Range
import org.springframework.data.redis.connection.RedisStandaloneConfiguration
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import java.net.URI
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Runs against a real Redis only when TEST_REDIS_URL is set. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RedisEventPublisherTest {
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

    @Test
    fun `adds the envelope under the payload field`(): Unit =
        runBlocking {
            assumeTrue(factory != null, "TEST_REDIS_URL not set")
            val stream = "test.${UUID.randomUUID()}"
            val publisher = RedisEventPublisher(redis, OutboxProperties())

            assertTrue(publisher.publish(stream, """{"eventId":"e1"}"""))

            val records =
                redis
                    .opsForStream<String, String>()
                    .range(stream, Range.unbounded())
                    .collectList()
                    .awaitSingle()
            assertEquals("""{"eventId":"e1"}""", records.single().value["payload"])
            redis.delete(stream).awaitSingle()
        }

    @Test
    fun `a broker error is reported as false`(): Unit =
        runBlocking {
            assumeTrue(factory != null, "TEST_REDIS_URL not set")
            val key = "test.${UUID.randomUUID()}"
            redis.opsForValue().set(key, "not a stream").awaitSingle()

            assertFalse(RedisEventPublisher(redis, OutboxProperties()).publish(key, "{}"))
            redis.delete(key).awaitSingle()
        }
}
