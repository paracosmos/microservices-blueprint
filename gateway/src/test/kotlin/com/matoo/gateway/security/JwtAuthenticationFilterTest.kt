package com.matoo.gateway.security

import com.matoo.core.constant.TraceConstants
import com.matoo.core.util.JwtUtil
import com.matoo.gateway.config.WhitelistConfig
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.mock.http.server.reactive.MockServerHttpRequest
import org.springframework.mock.web.server.MockServerWebExchange
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * 오프라인 단위 테스트: 필터를 직접 인스턴스화(컨텍스트 미로딩)하고 MockServerWebExchange 로
 * 요청을 구동한다. ES256 키는 런타임 생성한다.
 *
 * 검증 포인트: whitelist 통과, 유효 토큰 시 X-User-Id/X-Request-Id 주입,
 * Bearer 누락/무효 401, OPTIONS 프리플라이트 통과.
 */
class JwtAuthenticationFilterTest {
    private val keyPair: KeyPair =
        KeyPairGenerator
            .getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()

    private val publicPem: String = Base64.getEncoder().encodeToString(keyPair.public.encoded)
    private val privatePem: String = Base64.getEncoder().encodeToString(keyPair.private.encoded)

    private fun filter(): JwtAuthenticationFilter =
        JwtAuthenticationFilter(
            WhitelistConfig().apply { whitelist = listOf("/api/v1/auth/**") },
            publicPem,
        )

    /** 하위 체인이 받은 exchange 를 캡처한다. 호출되지 않으면 captured 는 null 로 남는다. */
    private class CapturingChain : WebFilterChain {
        var captured: ServerWebExchange? = null

        override fun filter(exchange: ServerWebExchange): Mono<Void> {
            captured = exchange
            return Mono.empty()
        }
    }

    private fun validToken(subject: String): String = JwtUtil.generateToken(subject = subject, privateKeyString = privatePem, ttl = 60_000L)

    @Test
    fun `whitelisted path skips auth and passes through`() {
        val exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/auth/login"))
        val chain = CapturingChain()

        filter().filter(exchange, chain).block()

        assertNotNull(chain.captured, "whitelisted request must reach the chain")
        // 인증 스킵 → 헤더 주입 없음
        assertNull(
            chain.captured!!
                .request.headers
                .getFirst(TraceConstants.HEADER_USER_ID),
        )
    }

    @Test
    fun `valid bearer token injects X-User-Id and X-Request-Id`() {
        val exchange =
            MockServerWebExchange.from(
                MockServerHttpRequest
                    .get("/api/v1/board/posts")
                    .header(HttpHeaders.AUTHORIZATION, "${TraceConstants.HEADER_PREFIX_BEARER}${validToken("user-123")}"),
            )
        val chain = CapturingChain()

        filter().filter(exchange, chain).block()

        assertNotNull(chain.captured, "authenticated request must reach the chain")
        assertEquals(
            "user-123",
            chain.captured!!
                .request.headers
                .getFirst(TraceConstants.HEADER_USER_ID),
        )
        assertNotNull(
            chain.captured!!
                .request.headers
                .getFirst(TraceConstants.HEADER_REQUEST_ID),
        )
    }

    @Test
    fun `missing bearer header returns 401 and does not reach chain`() {
        val exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/board/posts"))
        val chain = CapturingChain()

        filter().filter(exchange, chain).block()

        assertNull(chain.captured, "unauthenticated request must not reach the chain")
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.response.statusCode)
    }

    @Test
    fun `invalid token returns 401`() {
        val exchange =
            MockServerWebExchange.from(
                MockServerHttpRequest
                    .get("/api/v1/board/posts")
                    .header(HttpHeaders.AUTHORIZATION, "${TraceConstants.HEADER_PREFIX_BEARER}not-a-real-token"),
            )
        val chain = CapturingChain()

        filter().filter(exchange, chain).block()

        assertNull(chain.captured)
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.response.statusCode)
    }

    @Test
    fun `OPTIONS preflight passes through without auth`() {
        val exchange = MockServerWebExchange.from(MockServerHttpRequest.options("/api/v1/board/posts"))
        val chain = CapturingChain()

        filter().filter(exchange, chain).block()

        assertNotNull(chain.captured, "OPTIONS preflight must pass through")
    }
}
