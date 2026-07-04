package com.matoo.gateway.security

import com.matoo.core.constant.TraceConstants
import com.matoo.gateway.config.WhitelistConfig
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.mock.http.server.reactive.MockServerHttpRequest
import org.springframework.mock.web.server.MockServerWebExchange
import org.springframework.test.context.ActiveProfiles
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * 탈퇴 계정 복구 엔드포인트가 게이트웨이 whitelist 로 무인증 통과하는지 검증(계획서 §2.8).
 *
 * 실제 application.yml 의 router.whitelist 를 바인딩(@SpringBootTest)해 계약(설정에 두 경로 존재)을
 * 확인하고, 그 설정으로 구성한 JwtAuthenticationFilter 가 인증 헤더 없이도 요청을 하위 체인으로
 * 통과시키는지(= X-User-Id 미주입) 오프라인으로 구동한다.
 */
@SpringBootTest
@ActiveProfiles("test")
class RecoveryWhitelistTest {
    @Autowired
    lateinit var whitelistConfig: WhitelistConfig

    private class CapturingChain : WebFilterChain {
        var captured: ServerWebExchange? = null

        override fun filter(exchange: ServerWebExchange): Mono<Void> {
            captured = exchange
            return Mono.empty()
        }
    }

    // 화이트리스트 경로는 토큰을 파싱하지 않으므로 공개키는 더미로 충분하다.
    private fun filter() = JwtAuthenticationFilter(whitelistConfig, "test")

    @Test
    fun `application config whitelists both recovery endpoints`() {
        assertContains(whitelistConfig.whitelist, "/api/v1/user/recovery/request")
        assertContains(whitelistConfig.whitelist, "/api/v1/user/recovery/confirm")
    }

    @Test
    fun `recovery request passes through the filter without auth`() {
        val exchange =
            MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/user/recovery/request"),
            )
        val chain = CapturingChain()

        filter().filter(exchange, chain).block()

        assertNotNull(chain.captured, "whitelisted recovery request must reach the chain")
        assertNull(
            chain.captured!!
                .request.headers
                .getFirst(TraceConstants.HEADER_USER_ID),
        )
    }

    @Test
    fun `recovery confirm passes through the filter without auth`() {
        val exchange =
            MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/user/recovery/confirm"),
            )
        val chain = CapturingChain()

        filter().filter(exchange, chain).block()

        assertNotNull(chain.captured, "whitelisted recovery confirm must reach the chain")
        assertNull(
            chain.captured!!
                .request.headers
                .getFirst(TraceConstants.HEADER_USER_ID),
        )
    }
}
