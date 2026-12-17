package com.matoo.user.adapter.`in`.web

import com.matoo.core.constant.TraceConstants
import com.matoo.user.application.port.`in`.AdminMemberUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.server.CoWebFilter
import org.springframework.web.server.CoWebFilterChain
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono
import tools.jackson.module.kotlin.jacksonObjectMapper

/** Keeps out a suspended member whose access token has not expired yet: 403, or 503 when that cannot be told. */
@Component
class SuspendedMemberFilter(
    private val members: AdminMemberUseCase,
) : CoWebFilter() {
    private val log = LoggerFactory.getLogger(javaClass)

    override suspend fun filter(
        exchange: ServerWebExchange,
        chain: CoWebFilterChain,
    ) {
        val userId = exchange.request.headers.getFirst(TraceConstants.HEADER_USER_ID)
        val refusal = if (userId.isNullOrBlank()) null else refusal(userId)
        if (refusal == null) chain.filter(exchange) else exchange.refuse(refusal)
    }

    private class Refusal(
        val status: HttpStatus,
        val detail: String,
    )

    @Suppress("TooGenericExceptionCaught")
    private suspend fun refusal(userId: String): Refusal? =
        try {
            if (members.isSuspended(userId)) Refusal(HttpStatus.FORBIDDEN, "the account is suspended") else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            log.error("suspension could not be checked", e)
            Refusal(HttpStatus.SERVICE_UNAVAILABLE, "the account could not be checked, try again")
        }

    // Exception handlers of the controllers do not see what a filter throws.
    private suspend fun ServerWebExchange.refuse(refusal: Refusal) {
        response.statusCode = refusal.status
        response.headers.contentType = MediaType.APPLICATION_PROBLEM_JSON
        val problem =
            mapOf(
                "title" to refusal.status.reasonPhrase,
                "status" to refusal.status.value(),
                "detail" to refusal.detail,
                "instance" to request.path.value(),
            )
        response.writeWith(Mono.just(response.bufferFactory().wrap(json.writeValueAsBytes(problem)))).awaitSingleOrNull()
    }

    private companion object {
        val json = jacksonObjectMapper()
    }
}
