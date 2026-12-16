package com.matoo.user.adapter.out.session

import com.matoo.auth.application.port.out.RefreshTokenPort
import com.matoo.auth.application.port.out.SignInThrottlePort
import com.matoo.auth.application.port.out.ThrottleKey
import kotlinx.coroutines.runBlocking
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import org.springframework.data.redis.core.ReactiveValueOperations
import org.springframework.data.redis.core.script.RedisScript
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AuthSessionAdapterTest {
    private val throttle = mock(SignInThrottlePort::class.java)
    private val redis = mock(ReactiveStringRedisTemplate::class.java)

    @Suppress("UNCHECKED_CAST")
    private val values = mock(ReactiveValueOperations::class.java) as ReactiveValueOperations<String, String>
    private val adapter = AuthSessionAdapter(mock(RefreshTokenPort::class.java), throttle, redis, accessTtlSecs = 900)

    @Test
    fun `revoking lists the member past the access token lifetime and reinstating unlists`() =
        runBlocking {
            `when`(redis.opsForValue()).thenReturn(values)
            `when`(values.set("auth:deny:m1", "1", Duration.ofSeconds(1020))).thenReturn(Mono.just(true))
            `when`(redis.delete("auth:deny:m1")).thenReturn(Mono.just(1L))

            adapter.revokeAccess("m1")
            adapter.reinstateAccess("m1")

            verify(values).set("auth:deny:m1", "1", Duration.ofSeconds(1020))
            verify(redis).delete("auth:deny:m1")
            Unit
        }

    @Test
    fun `a password reset holds new sign-in methods as long as an access token lives and forgets failed sign-ins`() =
        runBlocking {
            `when`(redis.opsForValue()).thenReturn(values)
            `when`(values.set("auth:reset-hold:m1", "1", Duration.ofSeconds(1020))).thenReturn(Mono.just(true))

            adapter.holdNewSignInMethods("m1")
            adapter.resetSignInFailures("kim@example.com")

            verify(values).set("auth:reset-hold:m1", "1", Duration.ofSeconds(1020))
            verify(throttle).reset(ThrottleKey.SignIn("kim@example.com"))
        }

    @Test
    fun `the lock is taken once for 60 seconds and released with its token`() =
        runBlocking {
            `when`(redis.opsForValue()).thenReturn(values)
            `when`(values.setIfAbsent(eq("auth:member-lock:m1"), anyString(), eq(Duration.ofSeconds(60))))
                .thenReturn(Mono.just(true), Mono.just(false))
            val token = assertNotNull(adapter.lock("m1"))
            assertNull(adapter.lock("m1"), "held by the first caller")

            `when`(redis.execute(anyScript(), eq(listOf("auth:member-lock:m1")), eq(listOf(token)))).thenReturn(Flux.just(1L))
            adapter.unlock("m1", token)
            verify(redis).execute(anyScript(), eq(listOf("auth:member-lock:m1")), eq(listOf(token)))
            Unit
        }

    /** Registers an any-script matcher; the returned script is a placeholder Mockito ignores. */
    private fun anyScript(): RedisScript<Long> {
        any(RedisScript::class.java)
        return RedisScript.of("return 0", Long::class.java)
    }
}
