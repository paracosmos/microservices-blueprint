package com.matoo.user.adapter.`in`.web

import com.matoo.core.constant.TraceConstants
import com.matoo.user.adapter.`in`.web.dto.PushSubscribeRequest
import com.matoo.user.application.model.PushSubscribeCommand
import com.matoo.user.application.port.`in`.PushUseCase
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Push", description = "Web push API (subscribe, unsubscribe, test send)")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/users/me/push-subscriptions")
class PushController(
    private val pushUseCase: PushUseCase,
    // Application-lifetime scope (BackgroundTasks), so shutdown waits for a send in flight.
    private val backgroundScope: CoroutineScope,
) {
    companion object {
        /** Test sends handled at once in the background, for all members together; more are dropped. */
        const val MAX_PENDING_TESTS = 8

        private val log = LoggerFactory.getLogger(PushController::class.java)
    }

    private val pending = Semaphore(MAX_PENDING_TESTS)

    @Operation(
        summary = "Subscribe to web push",
        description =
            "Saves the caller's browser subscription (PushSubscription.toJSON()). The endpoint must be an https URL " +
                "of a known push service and the keys must have the P-256 and auth sizes (400). 404 for a withdrawn member.",
    )
    @PostMapping
    suspend fun subscribe(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @RequestBody req: PushSubscribeRequest,
    ): ResponseEntity<Void> {
        pushUseCase.subscribe(userId, PushSubscribeCommand.of(req.endpoint, req.keys.p256dh, req.keys.auth))
        return ResponseEntity.status(HttpStatus.CREATED).build()
    }

    @Operation(
        summary = "Unsubscribe from web push",
        description = "Deactivates the caller's subscription for the endpoint; 204 also for an unknown endpoint.",
    )
    @DeleteMapping
    suspend fun unsubscribe(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @RequestParam endpoint: String,
    ): ResponseEntity<Void> {
        pushUseCase.unsubscribe(userId, endpoint)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "Send a test web push",
        description = "Sends a test push to the caller's subscriptions in the background (202).",
    )
    // A failed test send is logged; nothing waits for it.
    @Suppress("TooGenericExceptionCaught")
    @PostMapping("/test")
    suspend fun testSend(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
    ): ResponseEntity<Void> {
        if (!pending.tryAcquire()) {
            log.warn("Too many push tests in flight; one dropped")
            return ResponseEntity.accepted().build()
        }
        // ATOMIC: the body, and so the release, runs even if the scope is already cancelled.
        backgroundScope.launch(start = CoroutineStart.ATOMIC) {
            try {
                pushUseCase.sendToUser(userId, "테스트", "Web Push 도착!")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.error("Test push not sent. userId={}", userId, e)
            } finally {
                pending.release()
            }
        }
        return ResponseEntity.accepted().build()
    }
}
