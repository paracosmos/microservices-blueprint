package com.matoo.auth.infrastructure.config.client

import io.netty.channel.ChannelOption
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.client.reactive.ReactorClientHttpConnector
import org.springframework.web.reactive.function.client.WebClient
import reactor.netty.http.client.HttpClient
import java.time.Duration

/**
 * Each client starts from a copy of the shared builder, so one client's headers never reach another,
 * and gives up on a provider after [PROVIDER_TIMEOUT].
 */
@Configuration
class ExternalWebClientConfig(
    @param:Qualifier("externalWebClientBuilder")
    private val externalBuilder: WebClient.Builder,
) {
    @Bean
    fun googleOAuthWebClient(
        @Value("\${google.oauth.uri}")
        baseUrl: String,
    ): WebClient =
        providerBuilder()
            .baseUrl(baseUrl)
            .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_FORM_URLENCODED_VALUE)
            .build()

    @Bean
    fun githubOAuthWebClient(
        @Value("\${github.oauth.uri:https://github.com}")
        baseUrl: String,
    ): WebClient = providerBuilder().baseUrl(baseUrl).build()

    /** GitHub's REST API, which refuses calls without a User-Agent. */
    @Bean
    fun githubApiWebClient(
        @Value("\${github.oauth.api-uri:https://api.github.com}")
        baseUrl: String,
    ): WebClient =
        providerBuilder()
            .baseUrl(baseUrl)
            .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
            .defaultHeader(HttpHeaders.USER_AGENT, "microservices-blueprint")
            .defaultHeader("X-GitHub-Api-Version", "2026-03-10")
            .build()

    private fun providerBuilder(): WebClient.Builder =
        externalBuilder.clone().clientConnector(
            ReactorClientHttpConnector(
                HttpClient
                    .create()
                    .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, PROVIDER_TIMEOUT.toMillis().toInt())
                    .responseTimeout(PROVIDER_TIMEOUT),
            ),
        )

    companion object {
        /** Upper bound for one provider call, as in the Rust services. */
        val PROVIDER_TIMEOUT: Duration = Duration.ofSeconds(10)
    }
}
