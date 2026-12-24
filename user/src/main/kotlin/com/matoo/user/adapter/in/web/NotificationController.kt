package com.matoo.user.adapter.`in`.web

import com.matoo.core.constant.TraceConstants
import com.matoo.user.adapter.`in`.web.dto.NotificationResponse
import com.matoo.user.adapter.`in`.web.dto.ReadNotificationsRequest
import com.matoo.user.application.port.`in`.NotificationInboxUseCase
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Notifications", description = "The member's own notifications")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/users/me/notifications")
class NotificationController(
    private val inbox: NotificationInboxUseCase,
) {
    @Operation(summary = "Own notifications", description = "The caller's latest 50, newest first; readAt is null while unread.")
    @GetMapping
    suspend fun list(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
    ): List<NotificationResponse> = inbox.latest(userId).map(NotificationResponse::from)

    @Operation(
        summary = "Mark notifications as read",
        description = "Marks 1 to 50 of the caller's notifications; ids that are unknown or already read are ignored (204).",
    )
    @PostMapping("/read")
    suspend fun read(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @RequestBody req: ReadNotificationsRequest,
    ): ResponseEntity<Unit> {
        inbox.markRead(userId, req.ids)
        return ResponseEntity.noContent().build()
    }
}
