package com.matoo.board.infrastructure.search

import com.matoo.core.event.EventsProperties
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import org.springframework.beans.factory.support.StaticListableBeanFactory
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SearchBreakerTest {
    private val settings = SearchProperties.Breaker()

    @Test
    fun `no breaker while the breaker or search is off`() {
        val off = SearchBreaker.of(enabled = true, settings.copy(enabled = false), null)
        assertNull(off.circuitBreaker)
        assertNull(off.retryHint())
        assertNull(SearchBreaker.of(enabled = false, settings, null).circuitBreaker)
    }

    @Test
    fun `the settings reach the breaker`() {
        val config = assertNotNull(SearchBreaker.of(enabled = true, settings, null).circuitBreaker).circuitBreakerConfig
        assertEquals(20, config.slidingWindowSize)
        assertEquals(10, config.minimumNumberOfCalls)
        assertEquals(50f, config.failureRateThreshold)
        assertEquals(3, config.permittedNumberOfCallsInHalfOpenState)
        assertEquals(Duration.ofSeconds(30), config.waitIntervalFunctionInOpenState.apply(1).let(Duration::ofMillis))
    }

    @Test
    fun `the hint is the rest of the open time, 1 s while half-open, none while closed`() {
        val breaker = SearchBreaker.of(enabled = true, settings, null)
        val cb = assertNotNull(breaker.circuitBreaker)
        assertNull(breaker.retryHint())
        cb.transitionToOpenState()
        val left = assertNotNull(breaker.retryHint())
        assertTrue(left > Duration.ofSeconds(29) && left <= Duration.ofSeconds(30), "$left")
        cb.transitionToHalfOpenState()
        assertEquals(Duration.ofSeconds(1), breaker.retryHint())
        cb.transitionToClosedState()
        assertNull(breaker.retryHint())
    }

    @Test
    fun `a breaker opened before its open time was seen hints the whole open time`() {
        val cb = CircuitBreaker.ofDefaults("seen-late")
        cb.transitionToOpenState()
        val left = assertNotNull(SearchBreaker(cb, Duration.ofSeconds(30)).retryHint())
        assertEquals(Duration.ofSeconds(30), left)
    }

    @Test
    fun `search on with the breaker off injects no breaker`() {
        val meters = StaticListableBeanFactory().getBeanProvider(MeterRegistry::class.java)
        val on = SearchProperties(enabled = true, url = "http://localhost:9200")
        assertNull(SearchConfig(on.copy(breaker = settings.copy(enabled = false)), EventsProperties()).searchBreaker(meters).circuitBreaker)
        assertNotNull(SearchConfig(on, EventsProperties()).searchBreaker(meters).circuitBreaker)
    }

    @Test
    fun `an open time that has passed still hints 1 s`() {
        val breaker = SearchBreaker.of(enabled = true, settings.copy(openMs = 1), null)
        assertNotNull(breaker.circuitBreaker).transitionToOpenState()
        Thread.sleep(5)
        assertEquals(Duration.ofSeconds(1), breaker.retryHint())
    }

    @Test
    fun `prometheus shows the state and the refused calls under the Rust services' names`() {
        val registry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        val cb = assertNotNull(SearchBreaker.of(enabled = true, settings, registry).circuitBreaker)
        val closed = registry.scrape().lines().single { it.startsWith("resilience4j_circuitbreaker_state{") && "state=\"closed\"" in it }
        assertEquals(1.0, value(closed), closed)
        cb.transitionToOpenState()
        assertFailsWith<CallNotPermittedException> { cb.acquirePermission() }
        val lines = registry.scrape().lines()
        val open = lines.single { it.startsWith("resilience4j_circuitbreaker_state{") && "state=\"open\"" in it }
        assertTrue("name=\"search\"" in open && value(open) == 1.0, open)
        val refused = lines.single { it.startsWith("resilience4j_circuitbreaker_not_permitted_calls_total{") }
        assertTrue("name=\"search\"" in refused && "kind=\"not_permitted\"" in refused && value(refused) == 1.0, refused)
        assertEquals(CircuitBreaker.State.OPEN, cb.state)
    }

    private fun value(line: String) = line.substringAfterLast(' ').toDouble()
}
