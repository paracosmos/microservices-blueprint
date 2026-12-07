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

@Tag(name = "Board Public", description = "게시글 조회 API (비인증 공개)")
@Validated
@RestController
@RequestMapping("/api/v1/board/public")
class BoardPublicController(
    private val boardQueryUseCase: BoardQueryUseCase,
) {
    companion object {
        private const val MAX_PAGE_SIZE = 100
    }

    // 리스트: 게시글 + 댓글 수 (댓글 본문 제외). 공개 엔드포인트이므로 페이지 크기를 상한으로 제한.
    @Operation(summary = "게시글 목록 조회", description = "게시글 목록과 각 게시글의 댓글 수를 페이지 단위로 조회한다. 작성일 from~to(양끝 포함)로 거를 수 있다. (size 최대 100)")
    @GetMapping
    suspend fun getPosts(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
    ): ResponseEntity<List<PostSummaryResponse>> {
        val limit = size.coerceIn(1, MAX_PAGE_SIZE)
        // offset 은 Long 으로 끝까지 전달(큰 page 값에서 Int 오버플로로 음수가 되는 것을 방지).
        val offset = page.coerceAtLeast(0).toLong() * limit
        val body =
            boardQueryUseCase
                .getPostList(limit, offset, DateRange(from, to, "작성일"))
                .map(PostSummaryResponse::from)
        return ResponseEntity.ok(body)
    }

    // 상세: 게시글 + 댓글 (작성자 내부 식별자 미노출)
    @Operation(summary = "게시글 상세 조회", description = "게시글 본문과 댓글 목록을 조회한다. 작성자 내부 식별자는 노출하지 않는다.")
    @GetMapping("/{postId}")
    suspend fun getPost(
        @PathVariable postId: String,
    ): ResponseEntity<PostCommentResponse> {
        val result = boardQueryUseCase.getPostWithComments(postId)
        return ResponseEntity.ok(PostCommentResponse.from(result))
    }
}
