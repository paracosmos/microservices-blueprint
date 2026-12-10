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
 * Sending mail with any recipient, subject and body is an open relay (spam/phishing) path.
 * External clients have no legitimate reason to send arbitrary mail, so this is isolated on an internal path.
 * The edge (Envoy) returns 404 for internal paths such as api/v1/user/internal.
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
