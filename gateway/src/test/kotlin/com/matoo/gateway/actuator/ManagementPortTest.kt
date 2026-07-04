package com.matoo.gateway.actuator

import com.matoo.core.constant.TraceConstants
import com.matoo.core.util.JwtUtil
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.core.env.Environment
import org.springframework.http.HttpHeaders
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.reactive.server.WebTestClient
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.assertEquals

/**
 * 게이트웨이 관리 포트 미분리(actuator 를 메인 포트에서 서빙) 검증 — 오프라인.
 *
 * 배경: 운영/local 은 관리 포트를 데이터 포트와 분리한다(management.server.port=${MANAGEMENT_SERVER_PORT:8090}).
 * 모니터링/프로브가 actuator 에 도달하려면 test 에서는 미분리가 필요하다.
 *
 * 확인 사항(변경 기록 02_implementer_changes_observability.md test-engineer 확인 요망):
 * application-test.yml 의 `management.server.port:` **빈 값 override 는 미분리에 실패**한다 —
 * 빈 값이 Integer 0 으로 바인딩되어 오히려 랜덤 포트의 **별도** 관리 서버가 뜬다(local.management.port != local.server.port).
 * 미분리는 관리 포트를 메인 server.port 와 **동일한 값**으로 지정해야 성립하므로,
 * 구현자가 명시한 폴백대로 이 테스트는 고정 포트(DEFINED_PORT)로 server/management 포트를 동일하게 맞춘다.
 *
 * 게이트웨이 전역 WebFilter(JwtAuthenticationFilter)는 whitelist 밖 요청을 미인증 시 401 로 막으므로,
 * actuator 200 검증은 유효 JWT 를 실어 수행한다(필터 통과 후 메인 포트 actuator 도달).
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
    properties = [
        // Fixed port below the Linux ephemeral range (32768-60999) so the management port can
        // equal the server port, which is what un-separates them in Spring Boot.
        "server.port=18099",
        "management.server.port=18099",
    ],
)
@ActiveProfiles("test")
class ManagementPortTest {
    @Autowired
    private lateinit var environment: Environment

    @Autowired
    private lateinit var webTestClient: WebTestClient

    @Test
    fun `management port is un-separated onto the main server port`() {
        val serverPort = environment.getProperty("local.server.port")
        val managementPort = environment.getProperty("local.management.port")
        assertEquals(
            serverPort,
            managementPort,
            "actuator must be served on the main port (server=$serverPort, management=$managementPort)",
        )
    }

    @Test
    fun `actuator health is reachable on the main port with a valid token`() {
        val token = JwtUtil.generateToken(subject = "user-1", privateKeyString = privatePem, ttl = 60_000L)

        webTestClient
            .get()
            .uri("/actuator/health")
            .header(HttpHeaders.AUTHORIZATION, "${TraceConstants.HEADER_PREFIX_BEARER}$token")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$.status")
            .isEqualTo("UP")
    }

    companion object {
        // Fixed ES256 keypair for the test: the public key is bound to jwt.access.public-key so the
        // gateway's JwtAuthenticationFilter validates a token we mint with the matching private key.
        private val keyPair =
            KeyPairGenerator
                .getInstance("EC")
                .apply { initialize(ECGenParameterSpec("secp256r1")) }
                .generateKeyPair()

        private val publicPem: String = Base64.getEncoder().encodeToString(keyPair.public.encoded)
        private val privatePem: String = Base64.getEncoder().encodeToString(keyPair.private.encoded)

        @JvmStatic
        @DynamicPropertySource
        fun jwtKey(registry: DynamicPropertyRegistry) {
            registry.add("jwt.access.public-key") { publicPem }
        }
    }
}
