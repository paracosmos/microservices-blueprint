package com.matoo.auth.adapter.out.redis

import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import reactor.core.publisher.Mono
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

class RedisSignInMethodHoldAdapterTest {
    private val redis = mock(ReactiveStringRedisTemplate::class.java)
    private val holds = RedisSignInMethodHoldAdapter(redis)

    @Test
    fun `the time left is rounded up to whole seconds and at least one`() =
        runBlocking {
            val left =
                mapOf(
                    Mono.empty<Duration>() to null,
                    Mono.just(Duration.ZERO) to 1L,
                    Mono.just(Duration.ofMillis(1)) to 1L,
                    Mono.just(Duration.ofMillis(60_001)) to 61L,
                    Mono.just(Duration.ofSeconds(60)) to 60L,
                )
            for ((answer, expected) in left) {
                `when`(redis.getExpire("auth:reset-hold:m1")).thenReturn(answer)
                assertEquals(expected, holds.remainingSecs("m1"))
            }
        }
}
