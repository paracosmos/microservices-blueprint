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

@Tag(name = "Terms", description = "약관 API (약관 조회, 사용자 동의)")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/user/terms")
class TermsController(
    private val termsUseCase: TermsUseCase,
    private val userTermsUseCase: UserTermsUseCase,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /**
     * 최신 약관 조회 (여러 타입 한번에)
     * 예: /api/v1/terms/latest?types=TOS,PRIVACY
     */
    @Operation(summary = "최신 약관 조회", description = "여러 타입의 최신 약관을 한 번에 조회한다. 예: types=TOS,PRIVACY")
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
     * 타입별 약관 히스토리
     */
    @Operation(summary = "약관 히스토리 조회", description = "특정 타입 약관의 버전 히스토리를 조회한다.")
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
     * 사용자 약관 동의
     */
    @Operation(summary = "약관 동의", description = "호출자(X-User-Id)의 약관 동의 내역을 저장한다.")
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
     * 사용자 동의 목록 조회
     */
    @Operation(summary = "약관 동의 목록 조회", description = "호출자(X-User-Id)의 약관 동의 목록을 조회한다.")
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
