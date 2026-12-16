package com.matoo.board.adapter.out.redis

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.data.redis.RedisConnectionFailureException
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import reactor.core.publisher.Mono
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MemberRevocationRedisAdapterTest {
    private val redis = mock(ReactiveStringRedisTemplate::class.java)
    private val adapter = MemberRevocationRedisAdapter(redis)

    @Test
    fun `a listed member is inactive and an unlisted one active`() =
        runBlocking {
            `when`(redis.hasKey("auth:deny:gone")).thenReturn(Mono.just(true))
            `when`(redis.hasKey("auth:deny:here")).thenReturn(Mono.just(false))
            assertFalse(adapter.isActive("gone"))
            assertTrue(adapter.isActive("here"))
        }

    @Test
    fun `a Redis failure is service unavailable`() =
        runBlocking {
            `when`(redis.hasKey("auth:deny:any")).thenReturn(Mono.error(RedisConnectionFailureException("down")))
            val e = assertFailsWith<DomainException> { adapter.isActive("any") }
            assertEquals(ErrorCode.SERVICE_UNAVAILABLE, e.errorCode)
        }

    @Test
    fun `cancellation is not turned into service unavailable`() =
        runBlocking {
            `when`(redis.hasKey("auth:deny:c")).thenReturn(Mono.error(CancellationException("cancelled")))
            assertFailsWith<CancellationException> { adapter.isActive("c") }
            Unit
        }
}
