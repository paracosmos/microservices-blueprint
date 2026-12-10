package com.matoo.user.adapter.out.cache

import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.springframework.data.redis.connection.RedisStandaloneConfiguration
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import java.net.URI
import java.util.UUID
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Runs against a real Redis only when TEST_REDIS_URL is set. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NotificationDedupRedisAdapterTest {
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
    fun `a key is claimed once`(): Unit =
        runBlocking {
            assumeTrue(factory != null, "TEST_REDIS_URL not set")
            val adapter = NotificationDedupRedisAdapter(redis)
            val key = "test:${UUID.randomUUID()}"

            assertTrue(adapter.claim(key))
            assertFalse(adapter.claim(key))
            assertTrue(redis.getExpire("notify:$key").awaitSingle().seconds > 0)
            redis.delete("notify:$key").awaitSingle()
        }
}
