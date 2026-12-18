package com.matoo.board.infrastructure.search

import com.matoo.board.adapter.`in`.cli.Command
import com.matoo.board.adapter.`in`.event.BoardSearchRedisListener
import com.matoo.board.adapter.`in`.event.PostChangedHandler
import com.matoo.board.adapter.out.search.DisabledPostSearch
import com.matoo.board.adapter.out.search.OpenSearchAdapter
import com.matoo.board.application.port.`in`.PostIndexUseCase
import com.matoo.board.application.port.out.PostSearchPort
import com.matoo.board.contracts.BoardEvents
import com.matoo.board.contracts.PostChangedEvent
import com.matoo.core.event.EventDispatcher
import com.matoo.core.event.EventsProperties
import com.matoo.core.event.amqp.AmqpConsumers
import com.matoo.core.event.dto.EventEnvelope
import io.micrometer.core.instrument.MeterRegistry
import io.netty.channel.ChannelOption
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import org.springframework.amqp.core.Declarables
import org.springframework.amqp.rabbit.connection.ConnectionFactory
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.reactive.ReactorClientHttpConnector
import org.springframework.web.reactive.function.client.WebClient
import reactor.netty.http.client.HttpClient
import java.net.URI
import java.net.URLDecoder
import java.time.Duration

/**
 * Post search: the engine adapter APP__SEARCH__ENABLED picks, and the indexer, a consumer of board's
 * own `board.events` in its own group ([GROUP]), so it keeps its place apart from user's. Chosen at run
 * time in the bean methods, not by bean conditions: a native image fixes conditions at build time.
 */
@Configuration
@EnableConfigurationProperties(SearchProperties::class)
@RegisterReflectionForBinding(EventEnvelope::class, PostChangedEvent::class)
class SearchConfig(
    private val props: SearchProperties,
    private val events: EventsProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** The engine's circuit breaker, only with search on. */
    @Bean
    fun searchBreaker(meterRegistry: ObjectProvider<MeterRegistry>): SearchBreaker =
        SearchBreaker.of(props.enabled, props.breaker, meterRegistry.ifAvailable)

    @Bean
    fun postSearchPort(
        @Qualifier("externalWebClientBuilder") builder: WebClient.Builder,
        searchBreaker: SearchBreaker,
    ): PostSearchPort {
        if (!props.enabled) return DisabledPostSearch()
        check(props.url.isNotBlank()) { "search is on (APP__SEARCH__ENABLED) but needs APP__SEARCH__URL" }
        // The parse error would quote the URL, credentials included.
        val uri =
            runCatching { URI(props.url.trim()) }.getOrNull()?.takeIf { it.host != null && it.scheme in setOf("http", "https") }
                ?: error("APP__SEARCH__URL is not an http(s) URL with a host (percent-encode special characters in the password)")
        val userInfo = uri.rawUserInfo
        val local = uri.host in setOf("localhost", "127.0.0.1", "[::1]", "::1")
        if (uri.scheme == "http" && userInfo != null && !local) {
            log.warn("APP__SEARCH__URL sends credentials over plain http; use https")
        }
        val base = URI(uri.scheme, null, uri.host, uri.port, uri.path, null, null).toString().trimEnd('/') + "/"
        val timeout = Duration.ofMillis(props.timeoutMs)
        // The engine API never redirects; following one could send the credentials elsewhere.
        val http =
            HttpClient
                .create()
                .followRedirect(false)
                .responseTimeout(timeout)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, props.timeoutMs.toInt())
        val client = builder.clone().baseUrl(base).clientConnector(ReactorClientHttpConnector(http))
        if (userInfo != null) client.defaultHeaders { it.setBasicAuth(credentials(userInfo).first, credentials(userInfo).second) }
        return OpenSearchAdapter(client.build(), props, searchBreaker)
    }

    /** Creates the first index at startup; an engine that is down is only a warning (writes retry, search answers 503). */
    @Bean
    fun searchStartup(port: PostSearchPort): ApplicationRunner =
        ApplicationRunner {
            if (port is OpenSearchAdapter) {
                runCatching { runBlocking { port.ensureReady() } }
                    .onFailure { log.warn("search index not ready at startup: {}", it.message) }
            }
        }

    /** The indexer's queues, only with search on: a queue nobody reads would keep every event. */
    @Bean
    fun searchEventsTopology(): Declarables =
        if (consumes()) AmqpConsumers.topology(BoardEvents.STREAM, GROUP, events.amqp.queueType) else Declarables()

    private fun consumes() = props.enabled && events.provider == EventsProperties.RABBITMQ

    @Bean
    fun searchEventsListener(
        connectionFactory: ConnectionFactory,
        rabbitTemplate: RabbitTemplate,
        indexUseCase: PostIndexUseCase,
    ): SimpleMessageListenerContainer =
        AmqpConsumers.listener(
            connectionFactory,
            rabbitTemplate,
            searchDispatcher(indexUseCase),
            BoardEvents.STREAM,
            GROUP,
            events.amqp.prefetch,
            autoStartup = consumes() && Command.current() == null,
        )

    /** Only the indexer's handler: the other handlers belong to the user.events consumer. */
    fun searchDispatcher(indexUseCase: PostIndexUseCase): EventDispatcher = EventDispatcher(listOf(PostChangedHandler(indexUseCase)))

    companion object {
        /** The indexer's consumer group on board.events. */
        const val GROUP = BoardSearchRedisListener.GROUP

        /** User and password of a URL's raw user info, percent-decoded. */
        internal fun credentials(rawUserInfo: String): Pair<String, String> {
            val (user, password) = rawUserInfo.split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            return decode(user) to decode(password)
        }

        // Percent-decoding only: a '+' in a password stays a '+'.
        private fun decode(s: String) =
            runCatching { URLDecoder.decode(s.replace("+", "%2B"), Charsets.UTF_8) }
                .getOrElse { error("APP__SEARCH__URL has a bad percent-encoding in its user info") }
    }
}
