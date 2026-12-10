package com.matoo.user.adapter.`in`.web

import com.matoo.core.constant.TraceConstants
import com.matoo.user.adapter.`in`.web.dto.AgreeTermsRequest
import com.matoo.user.adapter.`in`.web.dto.AgreeTermsResponse
import com.matoo.user.adapter.`in`.web.dto.TermsResponse
import com.matoo.user.adapter.`in`.web.dto.toResponse
import com.matoo.user.application.port.`in`.TermsUseCase
import com.matoo.user.application.port.`in`.UserTermsUseCase
import com.matoo.user.domain.model.terms.TermType
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Terms", description = "Terms API (read terms, user consent)")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/user/terms")
class TermsController(
    private val termsUseCase: TermsUseCase,
    private val userTermsUseCase: UserTermsUseCase,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /**
     * Latest terms (several types at once)
     * e.g. /api/v1/terms/latest?types=TOS,PRIVACY
     */
    @Operation(summary = "Get the latest terms", description = "Gets the latest terms of several types at once. e.g. types=TOS,PRIVACY")
    @GetMapping("/latest")
    suspend fun latest(
        @RequestParam types: List<TermType>,
    ): ResponseEntity<Map<TermType, TermsResponse>> {
        val res =
            withContext(ioDispatcher) { termsUseCase.getLatestTerms(types) }
                .mapValues { (_, t) -> t.toResponse() }
        return ResponseEntity.ok(res)
    }

    /**
     * Terms history by type
     */
    @Operation(summary = "Get the terms history", description = "Gets the version history of one type of terms.")
    @GetMapping("/{type}")
    suspend fun history(
        @PathVariable type: TermType,
    ): ResponseEntity<List<TermsResponse>> {
        val res =
            withContext(ioDispatcher) { termsUseCase.getTermsHistory(type) }
                .map { it.toResponse() }
        return ResponseEntity.ok(res)
    }

    /**
     * User consent to terms
     */
    @Operation(summary = "Agree to terms", description = "Saves the caller's (X-User-Id) consent to terms.")
    @PostMapping("/agreements")
    suspend fun agree(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @Valid @RequestBody req: AgreeTermsRequest,
    ): ResponseEntity<Void> {
        val agreeTerms = req.agreeTerms.map { it.toCommand() }
        withContext(ioDispatcher) { userTermsUseCase.agree(userId, agreeTerms) }
        return ResponseEntity.noContent().build()
    }

    /**
     * List the user's consents
     */
    @Operation(summary = "List terms consents", description = "Lists the caller's (X-User-Id) consents to terms.")
    @GetMapping("/agreements")
    suspend fun agreements(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
    ): ResponseEntity<List<AgreeTermsResponse>> {
        val body =
            withContext(ioDispatcher) { userTermsUseCase.getAgreements(userId) }
                .map { model -> AgreeTermsResponse.from(model) }
        return ResponseEntity.ok(body)
    }
}
