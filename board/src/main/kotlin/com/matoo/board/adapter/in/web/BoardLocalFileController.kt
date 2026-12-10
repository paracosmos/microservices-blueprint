package com.matoo.board.adapter.`in`.web

import com.matoo.board.application.model.FileInfo
import com.matoo.board.application.port.`in`.FileUseCase
import com.matoo.board.infrastructure.config.OpenApiConfig
import com.matoo.core.constant.TraceConstants
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.context.annotation.Profile
import org.springframework.http.ResponseEntity
import org.springframework.http.codec.multipart.FilePart
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController

/** Direct multipart upload for local development only; other profiles upload through presign. */
@Tag(name = "Board File", description = "Board file upload and delete API (authentication required)")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@Profile("local")
@RestController
@RequestMapping("/api/v1/board/files")
class BoardLocalFileController(
    private val fileUseCase: FileUseCase,
) {
    @Operation(summary = "Upload a file directly", description = "Uploads a multipart file directly. Exposed only in the local profile.")
    @PostMapping
    suspend fun uploadFile(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @RequestPart("file") filePart: FilePart,
    ): ResponseEntity<FileInfo> = ResponseEntity.ok(fileUseCase.upload(userId, filePart))
}
