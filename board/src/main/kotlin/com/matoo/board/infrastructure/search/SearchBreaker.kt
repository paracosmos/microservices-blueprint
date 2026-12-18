package com.matoo.board.infrastructure.search

import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import java.time.Duration

/**
 * The search engine's circuit breaker ([NAME]); [circuitBreaker] is null while the breaker or search is off.
 * Its state is exported as `resilience4j_circuitbreaker_*{name="search"}`, the names the Rust services use.
 */
class SearchBreaker(
    val circuitBreaker: CircuitBreaker?,
    private val openFor: Duration = Duration.ZERO,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // System.nanoTime() of the last move to OPEN; null until the listener has seen it.
    @Volatile private var openedAt: Long? = null

    init {
        circuitBreaker?.eventPublisher?.onStateTransition { event ->
            val rate = circuitBreaker.metrics.failureRate
            val to = event.stateTransition.toState
            if (to == CircuitBreaker.State.OPEN) {
                openedAt = System.nanoTime()
                log.warn("search circuit open for {} ms: {}% of the calls failed", openFor.toMillis(), rate)
            } else {
                openedAt = null
                log.info("search circuit {}", to.name.lowercase())
            }
        }
    }

    /** How long a search would be refused from now: the rest of the open time (at least 1 s), 1 s while half-open, else null. */
    fun retryHint(): Duration? =
        when (circuitBreaker?.state) {
            // Unseen yet: it has just opened.
            CircuitBreaker.State.OPEN -> maxOf(openedAt?.let { openFor.minusNanos(System.nanoTime() - it) } ?: openFor, HALF_OPEN_RETRY)

            CircuitBreaker.State.HALF_OPEN -> HALF_OPEN_RETRY

            else -> null
        }

    companion object {
        const val NAME = "search"

        /** What a refused half-open call is told to wait: one probe's worth. */
        val HALF_OPEN_RETRY: Duration = Duration.ofSeconds(1)

        /** A breaker with [settings], its metrics bound to [meterRegistry]; none when [enabled] is false. */
        fun of(
            enabled: Boolean,
            settings: SearchProperties.Breaker,
            meterRegistry: MeterRegistry?,
        ): SearchBreaker {
            if (!enabled || !settings.enabled) return SearchBreaker(null)
            val openFor = Duration.ofMillis(settings.openMs)
            val config =
                CircuitBreakerConfig
                    .custom()
                    .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                    .slidingWindowSize(settings.window)
                    .minimumNumberOfCalls(settings.minCalls)
                    .failureRateThreshold(settings.failureRate.toFloat())
                    .waitDurationInOpenState(openFor)
                    .permittedNumberOfCallsInHalfOpenState(settings.halfOpenCalls)
                    .build()
            val registry = CircuitBreakerRegistry.of(config)
            meterRegistry?.let { TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(registry).bindTo(it) }
            return SearchBreaker(registry.circuitBreaker(NAME), openFor)
        }
    }
}
