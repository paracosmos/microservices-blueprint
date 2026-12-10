package com.matoo.auth.adapter.out.redis

import com.matoo.auth.application.port.out.ThrottleKey
import com.matoo.auth.domain.model.RotateResult
import com.matoo.auth.infrastructure.config.AuthProperties
import kotlinx.coroutines.delay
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
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs against a real Redis only when TEST_REDIS_URL is set, like the Rust store tests. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RedisSessionStoreAdapterTest {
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

    private fun store(graceSecs: Long = 1): RedisSessionStoreAdapter {
        assumeTrue(factory != null, "TEST_REDIS_URL not set")
        return RedisSessionStoreAdapter(
            redis,
            AuthProperties(
                AuthProperties.Refresh(ttlSecs = 60, graceSecs = graceSecs),
                AuthProperties.SignIn(maxFailures = 3, windowSecs = 60),
            ),
        )
    }

    @Test
    fun `rotation spends the old token and keeps the member`() =
        runBlocking {
            val store = store()
            val first = store.issue("m-1")
            assertEquals(43, first.token.length)
            val second = assertIs<RotateResult.Rotated>(store.rotate(first.token))
            assertEquals("m-1", second.memberId)
            assertNotEquals(first.token, second.refresh.token)
            assertIs<RotateResult.Rotated>(store.rotate(second.refresh.token))
            assertEquals(RotateResult.Invalid, store.rotate("never-issued"))
        }

    @Test
    fun `reuse after the grace window revokes the family`() =
        runBlocking {
            val store = store()
            val first = store.issue("m-1")
            val second = assertIs<RotateResult.Rotated>(store.rotate(first.token))
            val sibling = assertIs<RotateResult.Rotated>(store.rotate(first.token))
            delay(1100)
            assertEquals(RotateResult.Reused, store.rotate(first.token))
            for (live in listOf(second.refresh.token, sibling.refresh.token)) {
                assertEquals(RotateResult.Invalid, store.rotate(live))
            }
        }

    @Test
    fun `a revoked session cannot come back through the grace window`() =
        runBlocking {
            val store = store(graceSecs = 30)
            val first = store.issue("m-1")
            val second = assertIs<RotateResult.Rotated>(store.rotate(first.token))
            store.revoke(second.refresh.token)
            assertEquals(RotateResult.Invalid, store.rotate(first.token))
            store.revoke("never-issued")
        }

    @Test
    fun `attempts over the limit lock the email until reset`() =
        runBlocking {
            val store = store()
            val email = "${UUID.randomUUID()}@example.com"
            repeat(3) { assertNull(store.attempt(ThrottleKey.SignIn(email))) }
            val wait = store.attempt(ThrottleKey.SignIn(email.uppercase()))
            assertTrue(wait != null && wait in 1..60)
            assertNull(store.attempt(ThrottleKey.PasswordChange(email)), "kinds count apart")
            store.reset(ThrottleKey.SignIn(email))
            assertNull(store.attempt(ThrottleKey.SignIn(email)))
        }

    @Test
    fun `revoking a member ends all of its families and no others`() =
        runBlocking {
            val store = store()
            val member = "m-${UUID.randomUUID()}"
            val a = store.issue(member)
            val b = assertIs<RotateResult.Rotated>(store.rotate(store.issue(member).token)).refresh
            val other = store.issue("o-${UUID.randomUUID()}")
            store.revokeMember(member)
            assertEquals(RotateResult.Invalid, store.rotate(a.token))
            assertEquals(RotateResult.Invalid, store.rotate(b.token))
            assertIs<RotateResult.Rotated>(store.rotate(other.token))
            store.revokeMember("never-issued")
        }

    @Test
    fun `keys match the Rust services`() {
        val signIn = { email: String -> RedisSessionStoreAdapter.failureKey(ThrottleKey.SignIn(email)) }
        assertEquals(signIn("Kim@Example.com "), signIn("kim@example.com"))
        assertTrue(signIn("kim@example.com").startsWith("auth:signin-fail:"))
        assertTrue(RedisSessionStoreAdapter.failureKey(ThrottleKey.PasswordChange("m-1")).startsWith("auth:pwchange-fail:"))
    }
}
