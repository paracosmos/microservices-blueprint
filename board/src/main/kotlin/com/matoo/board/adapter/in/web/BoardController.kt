package com.matoo.board.adapter.`in`.web

import com.matoo.board.adapter.`in`.web.dto.CommentCreateRequest
import com.matoo.board.adapter.`in`.web.dto.PostCreateRequest
import com.matoo.board.application.port.`in`.CommentUseCase
import com.matoo.board.application.port.`in`.PostUseCase
import com.matoo.board.domain.model.Post
import com.matoo.board.infrastructure.config.OpenApiConfig
import com.matoo.core.constant.TraceConstants
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Board", description = "게시글/댓글 작성 API (인증 필요)")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@Validated
@RestController
@RequestMapping("/api/v1/board")
class BoardController(
    private val postUseCase: PostUseCase,
    private val commentUseCase: CommentUseCase,
) {
    @Operation(summary = "게시글 작성", description = "제목과 본문으로 새 게시글을 생성한다.")
    @PostMapping("/posts")
    suspend fun createPost(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @Valid @RequestBody req: PostCreateRequest,
    ): ResponseEntity<Post> {
        val body = postUseCase.create(userId, req.title, req.content)
        return ResponseEntity.ok(body)
    }

    @Operation(summary = "게시글 수정", description = "본인이 작성한 게시글의 제목/본문을 수정한다.")
    @PutMapping("/posts/{postId}")
    suspend fun updatePost(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @PathVariable postId: String,
        @Valid @RequestBody req: PostCreateRequest,
    ): ResponseEntity<Post> {
        val body = postUseCase.update(postId, userId, req.title, req.content)
        return ResponseEntity.ok(body)
    }

    @Operation(summary = "게시글 삭제", description = "본인이 작성한 게시글을 삭제한다.")
    @DeleteMapping("/posts/{postId}")
    suspend fun deletePost(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @PathVariable postId: String,
    ): ResponseEntity<Unit> {
        postUseCase.delete(postId, userId)
        return ResponseEntity.ok().build()
    }

    @Operation(summary = "댓글 작성", description = "게시글에 댓글을 작성한다.")
    @PostMapping("/posts/{postId}/comments")
    suspend fun createComment(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @PathVariable postId: String,
        @Valid @RequestBody req: CommentCreateRequest,
    ): ResponseEntity<Unit> {
        commentUseCase.addComment(postId, userId, req.content)
        return ResponseEntity.ok().build()
    }
}
