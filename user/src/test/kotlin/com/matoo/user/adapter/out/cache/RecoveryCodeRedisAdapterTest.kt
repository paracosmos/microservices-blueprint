package com.matoo.user.adapter.out.cache

import com.matoo.user.infrastructure.config.recovery.RecoveryProperties
import kotlinx.coroutines.delay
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
import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
        return RecoveryCodeRedisAdapter(redis, RecoveryProperties(ttlSeconds = 60, maxAttempts = 2, cooldownSeconds = 1))
    }

    @Test
    fun `a new code waits for the cooldown and keeps the attempts alive`() =
        runBlocking {
            val store = store()
            val email = "${UUID.randomUUID()}@example.com"
            assertTrue(store.issue(email, "h1"))
            assertFalse(store.issue(email, "h2"), "within the cooldown")
            assertEquals(1L, store.incrementAttempts(email))
            redis.expire(RecoveryCodeRedisAdapter.attemptsKey(email), Duration.ofSeconds(2)).awaitSingle()
            delay(1100)
            assertTrue(store.issue(email, "h2"))
            assertEquals("h2", store.find(email))
            val ttl = redis.getExpire(RecoveryCodeRedisAdapter.attemptsKey(email)).awaitSingle()
            assertTrue(ttl.seconds > 2, "the count lives as long as the new code: ttl=$ttl")
            store.clear(email)
            assertNull(store.find(email))
        }

    @Test
    fun `no code is issued once the attempts are used up and keys hide the email`() =
        runBlocking {
            val store = store()
            val email = "${UUID.randomUUID()}@example.com"
            assertTrue(RecoveryCodeRedisAdapter.codeKey(email).startsWith("recovery:{"))
            assertFalse(RecoveryCodeRedisAdapter.codeKey(email).contains(email))
            redis.opsForValue().set(RecoveryCodeRedisAdapter.attemptsKey(email), "2").awaitSingle()
            assertFalse(store.issue(email, "h1"))
            assertNull(store.find(email))
            store.clear(email)
        }

    @Test
    fun `a counter left without a ttl gets one on the next attempt`() =
        runBlocking {
            val store = store()
            val email = "${UUID.randomUUID()}@example.com"
            redis.opsForValue().set(RecoveryCodeRedisAdapter.attemptsKey(email), "3").awaitSingle()
            assertEquals(4L, store.incrementAttempts(email))
            assertTrue(redis.getExpire(RecoveryCodeRedisAdapter.attemptsKey(email)).awaitSingle().seconds > 0)
            store.clear(email)
        }
}
