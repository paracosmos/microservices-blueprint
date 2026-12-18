package com.matoo.core.support.exception

import com.matoo.core.constant.TraceConstants
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.support.WebExchangeBindException
import org.springframework.web.reactive.function.client.WebClientRequestException
import org.springframework.web.reactive.function.client.WebClientResponseException
import org.springframework.web.server.MissingRequestValueException
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.server.ServerWebInputException
import java.net.URI

@ControllerAdvice
class GlobalExceptionHandler {
    private val logger = LoggerFactory.getLogger(this::class.java)

    // The edge sets x-user-id only for a verified token, so its absence means the caller is not signed in.
    @ExceptionHandler(MissingRequestValueException::class)
    fun handleMissingRequestValue(e: MissingRequestValueException): ResponseEntity<ProblemDetail> {
        val status =
            if (e.name.equals(TraceConstants.HEADER_USER_ID, ignoreCase = true)) HttpStatus.UNAUTHORIZED else HttpStatus.BAD_REQUEST
        return ResponseEntity.status(status).body(ProblemDetail.forStatus(status))
    }

    @ExceptionHandler(ServerWebInputException::class)
    fun handleServerWebInputException(e: ServerWebInputException): ResponseEntity<ProblemDetail> {
        val problemDetail = ProblemDetail.forStatus(e.statusCode)
        return ResponseEntity.badRequest().body(problemDetail)
    }

    @ExceptionHandler(WebExchangeBindException::class)
    fun handleWebExchangeBindException(e: WebExchangeBindException): ResponseEntity<ProblemDetail> {
        val error =
            e.bindingResult.fieldErrors.associate {
                it.field to (it.defaultMessage ?: HttpStatus.BAD_REQUEST.reasonPhrase)
            }
        val problemDetail =
            ProblemDetail.forStatus(e.statusCode).apply {
                setProperty("error", error)
            }
        return ResponseEntity.badRequest().body(problemDetail)
    }

    @ExceptionHandler(WebClientRequestException::class)
    fun handleWebClientRequestException(e: WebClientRequestException): ResponseEntity<ProblemDetail> {
        logger.error("handleWebClientRequestException", e)
        val problemDetail = ProblemDetail.forStatus(HttpStatus.SERVICE_UNAVAILABLE)
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(problemDetail)
    }

    // OWASP Error Handling Cheat Sheet: a provider's status and body stay in the log. Its 401
    // would otherwise read as "sign in again" to our clients.
    @ExceptionHandler(WebClientResponseException::class)
    fun handleWebClientResponseException(e: WebClientResponseException): ResponseEntity<ProblemDetail> {
        logger.error("upstream call failed: {} {}", e.statusCode, e.responseBodyAsString, e)
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(ProblemDetail.forStatus(HttpStatus.BAD_GATEWAY))
    }

    @ExceptionHandler(TooManyRequestsException::class)
    fun handleTooManyRequests(e: TooManyRequestsException): ResponseEntity<ProblemDetail> =
        retryLater(HttpStatus.TOO_MANY_REQUESTS, e.message, e.retryAfterSecs)

    @ExceptionHandler(LockedException::class)
    fun handleLocked(e: LockedException): ResponseEntity<ProblemDetail> = retryLater(HttpStatus.LOCKED, e.message, e.retryAfterSecs)

    @ExceptionHandler(ServiceUnavailableException::class)
    fun handleServiceUnavailable(e: ServiceUnavailableException): ResponseEntity<ProblemDetail> =
        retryLater(HttpStatus.SERVICE_UNAVAILABLE, e.message, e.retryAfterSecs)

    private fun retryLater(
        status: HttpStatus,
        detail: String?,
        retryAfterSecs: Long,
    ): ResponseEntity<ProblemDetail> =
        ResponseEntity
            .status(status)
            .header(HttpHeaders.RETRY_AFTER, retryAfterSecs.toString())
            .body(ProblemDetail.forStatusAndDetail(status, detail ?: "try again later"))

    @ExceptionHandler(ResponseStatusException::class)
    fun handleResponseStatusException(e: ResponseStatusException): ProblemDetail {
        val status = e.statusCode
        return ProblemDetail.forStatusAndDetail(status, e.reason ?: status.toString())
    }

    @ExceptionHandler(DomainException::class)
    fun handleDomainException(e: DomainException): ProblemDetail {
        val status = HttpStatus.valueOf(e.errorCode.status)
        return ProblemDetail.forStatusAndDetail(status, e.message ?: status.toString()).apply {
            e.type?.let { type = URI.create(it) }
        }
    }
}
