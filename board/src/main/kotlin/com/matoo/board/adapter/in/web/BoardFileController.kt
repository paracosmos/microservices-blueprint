package com.matoo.board.adapter.`in`.web

import com.matoo.board.application.model.FileInfo
import com.matoo.board.application.model.PresignCommand
import com.matoo.board.application.model.PresignResult
import com.matoo.board.application.port.`in`.FileUseCase
import com.matoo.board.infrastructure.config.OpenApiConfig
import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.orNotFound
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Board File", description = "Board file presign, confirm and delete API (authentication required)")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@Validated
@RestController
@RequestMapping("/api/v1/files")
class BoardFileController(
    private val fileUseCase: FileUseCase,
) {
    @Operation(
        summary = "Delete a file",
        description =
            "Deletes a file the caller uploaded: 204, or 404 for a missing or someone else's file. " +
                MEMBER_CHECK,
    )
    @DeleteMapping("/{fileId}")
    suspend fun deleteFile(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @PathVariable fileId: String,
    ): ResponseEntity<Unit> {
        if (!fileUseCase.delete(userId, fileId)) throw DomainException(ErrorCode.NOT_FOUND, "Not Found")
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "Issue an upload presign",
        description =
            "Pre-registers the file and returns how to upload it: " +
                "send the bytes with `method` to `uploadUrl` with `headers`. " +
                MEMBER_CHECK,
    )
    @PostMapping("/presign")
    suspend fun presign(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @Valid @RequestBody
        presignRequest: PresignCommand,
    ): ResponseEntity<PresignResult> {
        val body = fileUseCase.presign(userId, presignRequest)
        return ResponseEntity.status(HttpStatus.CREATED).body(body)
    }

    @Operation(
        summary = "Presign upload callback",
        description =
            "Checks the uploaded bytes and activates the file: " +
                "404 when the file or its object is missing, 413/415 on a mismatch. " +
                MEMBER_CHECK,
    )
    @PostMapping("/presign/{fileId}/callback")
    suspend fun presignCallback(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @PathVariable fileId: String,
    ): ResponseEntity<FileInfo> {
        val body = fileUseCase.presignCallback(userId, fileId).orNotFound()
        return ResponseEntity.ok(body)
    }

    private companion object {
        const val MEMBER_CHECK = "403 for a withdrawn member, 503 when the member check does not answer."
    }
}
