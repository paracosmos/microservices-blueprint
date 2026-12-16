package com.matoo.user.adapter.out.cache

import com.matoo.user.application.port.out.TokenIssue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Redis tests run only when TEST_REDIS_URL is set. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class VerificationTokenRedisAdapterTest {
    private var factory: LettuceConnectionFactory? = null
    private lateinit var redis: ReactiveStringRedisTemplate
    private val noon = Instant.parse("2027-01-15T12:00:00Z")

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

    /** A store under its own prefix, so tests do not share the daily total. */
    private fun store(
        dailyLimit: Long,
        prefix: String = "test-${UUID.randomUUID()}",
    ): VerificationTokenRedisAdapter {
        assumeTrue(factory != null, "TEST_REDIS_URL not set")
        return VerificationTokenRedisAdapter(redis, dailyLimit, prefix)
    }

    private suspend fun ttl(key: String): Long = redis.getExpire(key).awaitSingle().seconds

    @Test
    fun `the wait lasts until midnight UTC`() {
        assertEquals(43_200, VerificationTokenRedisAdapter.secondsToMidnight(noon))
        assertEquals(1, VerificationTokenRedisAdapter.secondsToMidnight(noon.plusSeconds(43_199)))
        assertEquals(86_400, VerificationTokenRedisAdapter.secondsToMidnight(noon.plusSeconds(43_200)))
    }

    @Test
    fun `a token names its member until dropped and only its hash is kept`() =
        runBlocking<Unit> {
            val prefix = "test-${UUID.randomUUID()}"
            val tokens = store(50, prefix)
            val token = assertIs<TokenIssue.Issued>(tokens.issueAt("m1", noon)).token
            assertEquals(43, token.length, "32 bytes in base64url")
            assertFalse(token in tokens.tokenKey(token))
            assertEquals("m1", tokens.owner(token))
            assertNull(tokens.owner("another"))

            assertTrue(ttl(tokens.tokenKey(token)) in 86_390..86_400)
            assertTrue(ttl("$prefix:sent:m1") in 50..60)
            for (key in listOf("$prefix:count:m1:20270115", "$prefix:total:20270115")) {
                assertTrue(ttl(key) in 172_790..172_800, key)
            }

            tokens.drop(token)
            assertNull(tokens.owner(token))
        }

    @Test
    fun `the key is the one the Rust services read`() {
        val offline = ReactiveStringRedisTemplate(LettuceConnectionFactory())
        val tokens = VerificationTokenRedisAdapter(offline, 50)
        // SHA-256 of "abc" (FIPS 180-2) in base64url.
        assertEquals("emailverify:token:ungWv48Bz-pBQUDeXa4iI7ADYaOWF3qctBD_YfIAFa0", tokens.tokenKey("abc"))
    }

    @Test
    fun `one of several requests at once gets a token`() =
        runBlocking<Unit> {
            val tokens = store(50)
            val answers = List(3) { async { tokens.issueAt("m1", noon) } }.awaitAll()
            assertEquals(1, answers.count { it is TokenIssue.Issued })
            assertTrue(assertIs<TokenIssue.Wait>(tokens.issueAt("m1", noon)).retryAfterSecs in 1..60)
        }

    @Test
    fun `a member gets five a day without using up the total`() =
        runBlocking<Unit> {
            val prefix = "test-${UUID.randomUUID()}"
            val tokens = store(6, prefix)
            repeat(5) {
                assertIs<TokenIssue.Issued>(tokens.issueAt("m1", noon))
                redis.delete("$prefix:sent:m1").awaitSingle()
            }
            repeat(3) { assertEquals(TokenIssue.Wait(43_200), tokens.issueAt("m1", noon)) }
            assertIs<TokenIssue.Issued>(tokens.issueAt("m2", noon))
            assertIs<TokenIssue.Issued>(tokens.issueAt("m1", noon.plusSeconds(43_200)), "the next day")
        }

    @Test
    fun `everyone waits for the next day once the total is used up`() =
        runBlocking<Unit> {
            val prefix = "test-${UUID.randomUUID()}"
            val tokens = store(1, prefix)
            assertIs<TokenIssue.Issued>(tokens.issueAt("m1", noon))
            repeat(2) { assertEquals(TokenIssue.Wait(43_200), tokens.issueAt("m2", noon)) }
            assertIs<TokenIssue.Issued>(store(2, prefix).issueAt("m2", noon), "refused requests are not counted")
        }

    @Test
    fun `the wait covers a cooldown that outlasts the day`() =
        runBlocking<Unit> {
            val tokens = store(1)
            val beforeMidnight = noon.plusSeconds(43_198)
            assertIs<TokenIssue.Issued>(tokens.issueAt("m1", beforeMidnight))
            assertTrue(assertIs<TokenIssue.Wait>(tokens.issueAt("m1", beforeMidnight)).retryAfterSecs in 50..60)
        }
}
