package com.matoo.user.adapter.`in`.web

import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.PageResponse
import com.matoo.user.adapter.`in`.web.dto.ConsentAnswersRequest
import com.matoo.user.adapter.`in`.web.dto.ConsentRecordResponse
import com.matoo.user.adapter.`in`.web.dto.ConsentsResponse
import com.matoo.user.adapter.`in`.web.dto.TermsResponse
import com.matoo.user.application.model.localeOrDefault
import com.matoo.user.application.port.`in`.TermsUseCase
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Terms", description = "Terms versions and the caller's consents")
@RestController
class TermsController(
    private val terms: TermsUseCase,
) {
    @Operation(summary = "Terms in effect", description = "The newest version of each kind that is in effect. Public.")
    @GetMapping("/api/v1/terms")
    suspend fun inEffect(
        @Parameter(description = LOCALE) @RequestParam(required = false) locale: String?,
    ): List<TermsResponse> = terms.inEffect(localeOrDefault(locale)).map(TermsResponse::from)

    @Operation(summary = "Versions of a kind", description = "Every version of TOS, PRIVACY or MARKETING, newest first. Public.")
    @GetMapping("/api/v1/terms/{kind}/versions")
    suspend fun versions(
        @PathVariable kind: String,
        @Parameter(description = LOCALE) @RequestParam(required = false) locale: String?,
    ): List<TermsResponse> = terms.versions(kind, localeOrDefault(locale)).map(TermsResponse::from)

    @Operation(summary = "My consents", description = "The caller's answer to each version in effect, and required ones still pending.")
    @SecurityRequirement(name = "bearerAuth")
    @GetMapping("/api/v1/users/me/consents")
    suspend fun consents(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @Parameter(description = LOCALE) @RequestParam(required = false) locale: String?,
    ): ConsentsResponse = ConsentsResponse.from(terms.status(userId, localeOrDefault(locale)))

    @Operation(
        summary = "Answer terms",
        description = "Agrees to or withdraws versions in effect. A required consent cannot be withdrawn (409).",
    )
    @SecurityRequirement(name = "bearerAuth")
    @PostMapping("/api/v1/users/me/consents")
    suspend fun answer(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @Valid @RequestBody req: ConsentAnswersRequest,
    ): ResponseEntity<Void> {
        terms.answer(userId, req.answers.map { it.termsId to it.agreed }, localeOrDefault(req.locale))
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "My consent history", description = "Every agreement and withdrawal, newest first.")
    @SecurityRequirement(name = "bearerAuth")
    @GetMapping("/api/v1/users/me/consents/history")
    suspend fun history(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "0") size: Int,
    ): PageResponse<ConsentRecordResponse> = PageResponse.from(terms.history(userId, PageQuery.of(page, size)), ConsentRecordResponse::from)

    private companion object {
        const val LOCALE = "ko or en. A version without a translation, or no value, gives the original in ko"
    }
}
