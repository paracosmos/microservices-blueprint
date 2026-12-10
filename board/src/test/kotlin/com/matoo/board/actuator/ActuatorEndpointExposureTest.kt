package com.matoo.board.actuator

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.reactive.server.WebTestClient

/**
 * Checks the default production exposure matrix (offline).
 *
 * board is a WebFlux app, so RANDOM_PORT starts a reactive Netty server,
 * and Spring Boot auto-configures a WebTestClient bound to that server.
 *
 * The production defaults in application.yml are
 *   management.endpoints.web.exposure.include = health,info,prometheus
 * so health/prometheus must be exposed and other endpoints such as env must not be (404).
 *
 * The aggregate /actuator/health is 200 (UP) offline because application-test.yml disables
 * the redis health indicator (management.health.redis.enabled=false).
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
