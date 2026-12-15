package com.matoo.auth.adapter.out.redis

import com.matoo.auth.application.port.out.MfaChallenge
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
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs against a real Redis only when TEST_REDIS_URL is set, like the Rust store tests. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RedisMfaStoreAdapterTest {
    private var factory: LettuceConnectionFactory? = null
    private lateinit var redis: ReactiveStringRedisTemplate

    @BeforeAll
    fun connect() {
        val url = System.getenv("TEST_REDIS_URL") ?: return
        val uri = URI(url)
        factory = LettuceConnectionFactory(RedisStandaloneConfiguration(uri.host, uri.port)).also { it.afterPropertiesSet() }
        redis = ReactiveStringRedisTemplate(factory!!)
    }

    @AfterAll
    fun close() {
        factory?.destroy()
    }

    private fun store(): RedisMfaStoreAdapter {
        assumeTrue(factory != null, "TEST_REDIS_URL not set")
        return RedisMfaStoreAdapter(redis, JsonMapper())
    }

    @Test
    fun `mfa state expires and steps are spent once`() =
        runBlocking {
            val store = store()
            val member = "m-mfa-${UUID.randomUUID()}"
            val challenge = MfaChallenge(member, "lt")
            val token = store.saveChallenge(challenge, 60)
            assertEquals(challenge, store.challenge(token))
            assertEquals(challenge, store.challenge(token), "kept for another try")
            assertTrue(store.endChallenge(token))
            assertFalse(store.endChallenge(token), "one winner")
            assertNull(store.challenge(token))

            store.saveEnrollment(member, "sealed-1", 60)
            store.saveEnrollment(member, "sealed-2", 60)
            assertEquals("sealed-2", store.enrollment(member))
            store.endEnrollment(member)
            assertNull(store.enrollment(member))

            assertTrue(store.spendStep(member, 42))
            assertFalse(store.spendStep(member, 42))
            assertTrue(store.spendStep(member, 43))
        }

    @Test
    fun `a challenge the Rust services wrote is read here`() =
        runBlocking {
            val store = store()
            val token = "rust-${UUID.randomUUID()}"
            redis
                .opsForValue()
                .set("auth:mfa-challenge:${RedisSessionStoreAdapter.hash(token)}", """{"member_id":"m-9","link_token":null}""")
                .awaitSingle()
            assertEquals(MfaChallenge("m-9", null), store.challenge(token))
            store.endChallenge(token)
            Unit
        }
}
