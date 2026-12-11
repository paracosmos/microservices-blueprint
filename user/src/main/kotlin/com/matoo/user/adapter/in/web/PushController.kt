package com.matoo.user.adapter.`in`.web

import com.matoo.core.constant.TraceConstants
import com.matoo.user.adapter.`in`.web.dto.PushSubscribeRequest
import com.matoo.user.application.model.PushSubscribeCommand
import com.matoo.user.application.port.`in`.PushUseCase
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Push", description = "Web push API (subscribe, unsubscribe)")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/users/me/push-subscriptions")
class PushController(
    private val pushUseCase: PushUseCase,
) {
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
    ): ResponseEntity<Unit> {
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
    ): ResponseEntity<Unit> {
        pushUseCase.unsubscribe(userId, endpoint)
        return ResponseEntity.noContent().build()
    }
}
