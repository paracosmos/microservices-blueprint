package com.matoo.board.adapter.`in`.web

import com.matoo.board.application.model.FileInfo
import com.matoo.board.application.model.PresignCommand
import com.matoo.board.application.model.PresignResult
import com.matoo.board.application.port.`in`.FileUseCase
import com.matoo.board.infrastructure.config.OpenApiConfig
import com.matoo.core.constant.TraceConstants
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.context.annotation.Profile
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.codec.multipart.FilePart
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Board File", description = "Board file upload and delete API (authentication required)")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@Validated
@RestController
@RequestMapping("/api/v1/board/files")
class BoardFileController(
    private val fileUseCase: FileUseCase,
) {
    @Operation(summary = "Upload a file directly", description = "Uploads a multipart file directly. Exposed only in the local profile.")
    @Profile("local")
    @PostMapping
    suspend fun uploadFile(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @RequestPart("file") filePart: FilePart,
    ): ResponseEntity<FileInfo> {
        val file = fileUseCase.upload(userId, filePart)
        return ResponseEntity.ok(file)
    }

    @Operation(summary = "Delete a file", description = "Deletes a file the caller uploaded.")
    @DeleteMapping("/{fileId}")
    suspend fun uploadFile(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @PathVariable fileId: String,
    ): ResponseEntity<Unit> {
        fileUseCase.delete(userId, fileId)
        return ResponseEntity.ok().build()
    }

    @Operation(summary = "Issue an upload presign", description = "Presigns a URL for a direct client upload and pre-registers the file.")
    @PostMapping("/presign")
    suspend fun presign(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @Valid @RequestBody
        presignRequest: PresignCommand,
    ): ResponseEntity<PresignResult> {
        val body = fileUseCase.presign(userId, presignRequest)
        return ResponseEntity.status(HttpStatus.CREATED).body(body)
    }

    @Operation(summary = "Presign upload callback", description = "Confirms the file state (ACTIVE) after a presigned upload completes.")
    @PostMapping("/presign/{fileId}/callback")
    suspend fun presignCallback(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @PathVariable fileId: String,
    ): ResponseEntity<FileInfo> {
        val body = fileUseCase.presignCallback(userId, fileId)
        return ResponseEntity.ok().body(body)
    }
}
