package com.matoo.user.adapter.out.client

import com.matoo.user.application.port.out.EmailSenderPort
import com.matoo.user.domain.model.notification.EmailMessage
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.client.reactive.ReactorClientHttpConnector
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.awaitExchange
import org.springframework.web.reactive.function.client.bodyToMono
import reactor.netty.http.client.HttpClient
import tools.jackson.databind.json.JsonMapper
import java.time.Duration

/** Sends mail through the Resend HTTPS API; failures name the status and Resend's error name, never the recipient. */
class ResendEmailClientAdapter(
    builder: WebClient.Builder,
    apiKey: String,
    private val defaultFrom: String,
    url: String = URL,
    private val timeout: Duration = TIMEOUT,
) : EmailSenderPort {
    private val client =
        builder
            .clone()
            // Redirects are not followed, so the key reaches Resend only.
            .clientConnector(ReactorClientHttpConnector(HttpClient.create().followRedirect(false)))
            .baseUrl(url)
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer $apiKey")
            // Resend answers 403 to a request without a User-Agent.
            .defaultHeader(HttpHeaders.USER_AGENT, USER_AGENT)
            .build()

    override suspend fun send(message: EmailMessage) {
        val (status, errorName) =
            withTimeoutOrNull(timeout.toMillis()) { post(message) } ?: error("Resend did not answer within $timeout")
        if (status.is2xxSuccessful) return
        QUOTAS[errorName]?.let { log.error("mail quota exceeded: quota={}", it) }
        error("Resend answered ${status.value()} $errorName".trimEnd())
    }

    /** The answer's status and, for a failure, Resend's error name (empty when there is none). */
    private suspend fun post(message: EmailMessage): Pair<HttpStatusCode, String> =
        client
            .post()
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(request(message))
            .awaitExchange { response ->
                val status = response.statusCode()
                val body =
                    response
                        .bodyToMono<String>()
                        .onErrorReturn("")
                        .defaultIfEmpty("")
                        .awaitSingle()
                status to if (status.is2xxSuccessful) "" else errorName(body)
            }

    private fun request(message: EmailMessage): Map<String, String> =
        buildMap {
            put("from", message.from?.takeIf { it.isNotBlank() } ?: defaultFrom)
            put("to", message.to)
            put("subject", message.subject)
            put(if (message.isHtml) "html" else "text", message.body)
            message.replyTo?.takeIf { it.isNotBlank() }?.let { put("reply_to", it) }
        }

    private fun errorName(body: String): String =
        runCatching { JSON.readTree(body).path("name").asString("") }
            .getOrDefault("")
            .takeIf { name -> name.all { it in 'a'..'z' || it == '_' } }
            .orEmpty()

    private companion object {
        const val URL = "https://api.resend.com/emails"
        const val USER_AGENT = "blueprint-user"
        val TIMEOUT: Duration = Duration.ofSeconds(5)

        /** Error names of the sending quotas; a rate limit is not one. */
        val QUOTAS = mapOf("daily_quota_exceeded" to "daily", "monthly_quota_exceeded" to "monthly")
        val JSON: JsonMapper = JsonMapper.shared()
        val log = LoggerFactory.getLogger(ResendEmailClientAdapter::class.java)
    }
}
