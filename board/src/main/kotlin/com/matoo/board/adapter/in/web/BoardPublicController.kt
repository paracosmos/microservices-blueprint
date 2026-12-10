package com.matoo.board.adapter.`in`.web

import com.matoo.board.adapter.`in`.web.dto.PostCommentResponse
import com.matoo.board.adapter.`in`.web.dto.PostSummaryResponse
import com.matoo.board.application.port.`in`.BoardQueryUseCase
import com.matoo.core.support.query.DateRange
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

@Tag(name = "Board Public", description = "Post read API (public, no authentication)")
@Validated
@RestController
@RequestMapping("/api/v1/board/public")
class BoardPublicController(
    private val boardQueryUseCase: BoardQueryUseCase,
) {
    companion object {
        private const val MAX_PAGE_SIZE = 100
    }

    // List: posts + comment counts (no comment bodies). A public endpoint, so the page size is capped.
    @Operation(
        summary = "List posts",
        description = "Lists posts with comment counts by page, filtered by creation date from~to (inclusive). size <= 100.",
    )
    @GetMapping
    suspend fun getPosts(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
    ): ResponseEntity<List<PostSummaryResponse>> {
        val limit = size.coerceIn(1, MAX_PAGE_SIZE)
        // Pass offset as a Long all the way (a large page value would overflow Int into a negative).
        val offset = page.coerceAtLeast(0).toLong() * limit
        val body =
            boardQueryUseCase
                .getPostList(limit, offset, DateRange(from, to, "작성일"))
                .map(PostSummaryResponse::from)
        return ResponseEntity.ok(body)
    }

    // Detail: post + comments (the author's internal id is not exposed)
    @Operation(summary = "Get a post", description = "Gets a post body and its comments. The author's internal id is not exposed.")
    @GetMapping("/{postId}")
    suspend fun getPost(
        @PathVariable postId: String,
    ): ResponseEntity<PostCommentResponse> {
        val result = boardQueryUseCase.getPostWithComments(postId)
        return ResponseEntity.ok(PostCommentResponse.from(result))
    }
}
