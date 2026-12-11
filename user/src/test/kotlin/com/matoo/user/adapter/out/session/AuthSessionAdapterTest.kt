package com.matoo.user.adapter.out.session

import com.matoo.auth.application.port.out.RefreshTokenPort
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import org.springframework.data.redis.core.ReactiveValueOperations
import reactor.core.publisher.Mono
import java.time.Duration
import kotlin.test.Test

class AuthSessionAdapterTest {
    private val redis = mock(ReactiveStringRedisTemplate::class.java)

    @Suppress("UNCHECKED_CAST")
    private val values = mock(ReactiveValueOperations::class.java) as ReactiveValueOperations<String, String>
    private val adapter = AuthSessionAdapter(mock(RefreshTokenPort::class.java), redis, accessTtlSecs = 900)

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
}
