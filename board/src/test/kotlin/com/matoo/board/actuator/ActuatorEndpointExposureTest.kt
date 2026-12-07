package com.matoo.board.actuator

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.reactive.server.WebTestClient

/**
 * 운영 기본 노출 매트릭스 검증(오프라인).
 *
 * board 는 WebFlux 앱이라 RANDOM_PORT 로 Netty 리액티브 서버가 기동되고,
 * Spring Boot 가 그 서버에 바인딩된 WebTestClient 를 자동 구성한다.
 *
 * application.yml 의 운영 기본값:
 *   management.endpoints.web.exposure.include = health,info,prometheus
 * 이므로 health/prometheus 는 노출, env 등 그 밖의 엔드포인트는 미노출(404)이어야 한다.
 *
 * 집계 /actuator/health 는 application-test.yml 에서 redis 헬스 인디케이터를
 * 비활성화(management.health.redis.enabled=false)했기 때문에 오프라인에서도 200(UP)이다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@AutoConfigureWebTestClient
class ActuatorEndpointExposureTest {
    @Autowired
    private lateinit var webTestClient: WebTestClient

    @Test
    fun `aggregate health is 200 UP while offline`() {
        webTestClient
            .get()
            .uri("/actuator/health")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$.status")
            .isEqualTo("UP")
    }

    @Test
    fun `liveness probe group is exposed and UP`() {
        webTestClient
            .get()
            .uri("/actuator/health/liveness")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$.status")
            .isEqualTo("UP")
    }

    @Test
    fun `readiness probe group is exposed and UP`() {
        webTestClient
            .get()
            .uri("/actuator/health/readiness")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$.status")
            .isEqualTo("UP")
    }

    @Test
    fun `prometheus endpoint is exposed with jvm metrics`() {
        webTestClient
            .get()
            .uri("/actuator/prometheus")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody(String::class.java)
            .value { body -> assert(body?.contains("jvm_") == true) { "prometheus body must contain jvm_ metrics" } }
    }

    @Test
    fun `env endpoint is not exposed and returns 404`() {
        webTestClient
            .get()
            .uri("/actuator/env")
            .exchange()
            .expectStatus()
            .isNotFound
    }
}
