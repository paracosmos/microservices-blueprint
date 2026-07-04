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

@Tag(name = "Push", description = "웹푸시 API (구독, 구독 해제, 테스트 발송)")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/user/push")
class PushController(
    private val pushUseCase: PushUseCase,
) {
    @Operation(summary = "웹푸시 구독", description = "호출자(X-User-Id)의 웹푸시 구독 정보를 등록한다.")
    @PostMapping("/subscribe")
    suspend fun subscribe(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @RequestBody req: PushSubscribeRequest,
    ): ResponseEntity<Void> {
        pushUseCase.subscribe(
            userId,
            PushSubscribeCommand(
                endpoint = req.endpoint,
                p256dh = req.keys.p256dh,
                auth = req.keys.auth,
            ),
        )
        return ResponseEntity.status(HttpStatus.CREATED).build()
    }

    @Operation(summary = "웹푸시 구독 해제", description = "지정한 endpoint 의 구독을 비활성화한다.")
    @DeleteMapping("/subscribe")
    suspend fun unsubscribe(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @RequestParam endpoint: String,
    ): ResponseEntity<Void> {
        pushUseCase.unsubscribe(userId, endpoint)
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "웹푸시 테스트 발송", description = "호출자(X-User-Id)에게 테스트 푸시 알림을 발송한다.")
    @PostMapping("/test-send")
    suspend fun testSend(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
    ): ResponseEntity<Void> {
        pushUseCase.sendToUser(userId, "테스트", "Web Push 도착!")
        return ResponseEntity.ok().build()
    }
}
