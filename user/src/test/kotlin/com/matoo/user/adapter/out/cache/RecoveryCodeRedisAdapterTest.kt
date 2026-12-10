package com.matoo.user.adapter.out.cache

import com.matoo.user.infrastructure.config.recovery.RecoveryProperties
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
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs against a real Redis only when TEST_REDIS_URL is set. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RecoveryCodeRedisAdapterTest {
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

    private fun store(): RecoveryCodeRedisAdapter {
        assumeTrue(factory != null, "TEST_REDIS_URL not set")
        return RecoveryCodeRedisAdapter(redis, RecoveryProperties(ttlSeconds = 60))
    }

    @Test
    fun `attempts count up with a ttl and survive a new code`() =
        runBlocking {
            val store = store()
            val email = "${UUID.randomUUID()}@example.com"
            store.issue(email, "h1")
            assertEquals(1L, store.incrementAttempts(email))
            store.issue(email, "h2")
            assertEquals(2L, store.incrementAttempts(email))
            val ttl = redis.getExpire("recovery:attempts:$email").awaitSingle()
            assertTrue(ttl.seconds in 1..60, "ttl=$ttl")
            store.clear(email)
            assertNull(store.find(email))
        }

    @Test
    fun `a counter left without a ttl gets one on the next attempt`() =
        runBlocking {
            val store = store()
            val email = "${UUID.randomUUID()}@example.com"
            redis.opsForValue().set("recovery:attempts:$email", "3").awaitSingle()
            assertEquals(4L, store.incrementAttempts(email))
            assertTrue(redis.getExpire("recovery:attempts:$email").awaitSingle().seconds > 0)
            store.clear(email)
        }
}
