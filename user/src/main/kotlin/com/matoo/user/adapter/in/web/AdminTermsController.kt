package com.matoo.user.adapter.`in`.web

import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.auth.AdminGuard
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.PageResponse
import com.matoo.core.support.query.oneOf
import com.matoo.user.adapter.`in`.web.dto.AdminTermsResponse
import com.matoo.user.adapter.`in`.web.dto.PublishTermsRequest
import com.matoo.user.adapter.`in`.web.dto.TermsTranslationResponse
import com.matoo.user.adapter.`in`.web.dto.TranslateTermsRequest
import com.matoo.user.application.port.`in`.AdminTermsUseCase
import com.matoo.user.domain.model.terms.TermsKind
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/** There is no way to change or delete a version: consents point at the text the member saw. */
@Tag(name = "Admin terms", description = "Publishing terms versions")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/admin/terms")
class AdminTermsController(
    private val terms: AdminTermsUseCase,
) {
    @Operation(
        summary = "Every version",
        description = "Those not yet in effect included, by effective time, newest first.",
    )
    @GetMapping
    suspend fun list(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "0") size: Int,
        @RequestParam(required = false) kind: String?,
    ): PageResponse<AdminTermsResponse> {
        val actorId = AdminGuard.requireAdmin(userId, role)
        val only = oneOf("kind", kind, TermsKind.entries.associateBy { it.name })
        return PageResponse.from(terms.published(actorId, only, PageQuery.of(page, size)), AdminTermsResponse::from)
    }

    @Operation(
        summary = "Publish a version",
        description =
            "It cannot be changed afterwards, is public at once among the versions of its kind, and members are asked " +
                "for consent once it is in effect. 409 when the kind already has the version or the effective time.",
    )
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    suspend fun publish(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @RequestBody req: PublishTermsRequest,
    ): AdminTermsResponse = AdminTermsResponse.from(terms.publish(AdminGuard.requireAdmin(userId, role), req.toDraft()))

    @Operation(
        summary = "Add a translation",
        description =
            "Readers who ask for the language get this text instead of the original. It cannot be changed afterwards: " +
                "correct one by publishing a new version. 404 for an unknown version, 409 when it has one in the language.",
    )
    @PostMapping("/{id}/translations")
    @ResponseStatus(HttpStatus.CREATED)
    suspend fun translate(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @PathVariable id: String,
        @RequestBody req: TranslateTermsRequest,
    ): TermsTranslationResponse = TermsTranslationResponse.from(terms.translate(AdminGuard.requireAdmin(userId, role), id, req.toDraft()))
}
