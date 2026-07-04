package com.matoo.user.adapter.`in`.api

import com.matoo.user.adapter.`in`.web.dto.EmailRequest
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.domain.model.notification.EmailMessage
import io.swagger.v3.oas.annotations.Hidden
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 임의 수신자/제목/본문으로 메일을 보내는 것은 오픈 릴레이(스팸/피싱) 경로다.
 * 외부 클라이언트가 임의 메일을 보낼 정당한 이유가 없으므로 내부 전용(internal) 경로로 격리한다.
 * 게이트웨이의 block-user-internal 라우트가 api/v1/user/internal 하위 경로를 404 로 차단한다.
 */
@Hidden
@Validated
@RestController
@RequestMapping("/api/v1/user/internal/email")
class EmailInternalController(
    private val emailUseCase: EmailUseCase,
) {
    @PostMapping("/send")
    suspend fun send(
        @RequestBody req: EmailRequest,
    ): ResponseEntity<Void> {
        emailUseCase.send(
            EmailMessage(
                to = req.to,
                subject = req.subject,
                body = req.body,
                isHtml = req.isHtml,
            ),
        )
        return ResponseEntity.ok().build()
    }
}
