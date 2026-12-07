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

@Tag(name = "Board File", description = "게시판 파일 업로드/삭제 API (인증 필요)")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@Validated
@RestController
@RequestMapping("/api/v1/board/files")
class BoardFileController(
    private val fileUseCase: FileUseCase,
) {
    @Operation(summary = "파일 직접 업로드", description = "멀티파트 파일을 직접 업로드한다. local 프로파일에서만 노출된다.")
    @Profile("local")
    @PostMapping
    suspend fun uploadFile(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @RequestPart("file") filePart: FilePart,
    ): ResponseEntity<FileInfo> {
        val file = fileUseCase.upload(userId, filePart)
        return ResponseEntity.ok(file)
    }

    @Operation(summary = "파일 삭제", description = "본인이 업로드한 파일을 삭제한다.")
    @DeleteMapping("/{fileId}")
    suspend fun uploadFile(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @PathVariable fileId: String,
    ): ResponseEntity<Unit> {
        fileUseCase.delete(userId, fileId)
        return ResponseEntity.ok().build()
    }

    @Operation(summary = "업로드 presign 발급", description = "클라이언트 직접 업로드용 presigned URL 을 발급하고 파일 메타를 선등록한다.")
    @PostMapping("/presign")
    suspend fun presign(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @Valid @RequestBody
        presignRequest: PresignCommand,
    ): ResponseEntity<PresignResult> {
        val body = fileUseCase.presign(userId, presignRequest)
        return ResponseEntity.status(HttpStatus.CREATED).body(body)
    }

    @Operation(summary = "presign 업로드 콜백", description = "presign 업로드 완료 후 파일 상태를 확정(ACTIVE)한다.")
    @PostMapping("/presign/{fileId}/callback")
    suspend fun presignCallback(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @PathVariable fileId: String,
    ): ResponseEntity<FileInfo> {
        val body = fileUseCase.presignCallback(userId, fileId)
        return ResponseEntity.ok().body(body)
    }
}
