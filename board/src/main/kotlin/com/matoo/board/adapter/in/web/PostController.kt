package com.matoo.board.adapter.`in`.web

import com.matoo.board.adapter.`in`.web.dto.CommentCreateRequest
import com.matoo.board.adapter.`in`.web.dto.CommentResponse
import com.matoo.board.adapter.`in`.web.dto.PostCreateRequest
import com.matoo.board.adapter.`in`.web.dto.PostResponse
import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.port.`in`.BoardQueryUseCase
import com.matoo.board.application.port.`in`.CommentUseCase
import com.matoo.board.application.port.`in`.PostSearchUseCase
import com.matoo.board.application.port.`in`.PostUseCase
import com.matoo.board.infrastructure.config.OpenApiConfig
import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.PageResponse
import com.matoo.core.support.query.SearchText
import com.matoo.core.support.query.Sort
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.server.reactive.ServerHttpRequest
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * Posts and comments: reads are public, writes need a member, and a post or comment is changed only by its author.
 * Writes run a command, then answer with the query-side view of what they changed; reads use queries only.
 * Both sides use one database, so the view already holds the change. A post deleted between the two answers
 * 404, as any later read would.
 */
@Tag(name = "Posts", description = "Posts and comments: reads are public, writes need a signed-in member")
@Validated
@RestController
@RequestMapping("/api/v1/posts")
class PostController(
    private val boardQueryUseCase: BoardQueryUseCase,
    private val postUseCase: PostUseCase,
    private val commentUseCase: CommentUseCase,
    private val searchUseCase: PostSearchUseCase,
) {
    @Operation(
        summary = "List posts",
        description =
            "Sorted by createdAt: `createdAt,desc` (default) or `createdAt,asc`. " +
                "size 0 means 20, size <= 100, page <= 1000; from/to are inclusive UTC dates.",
    )
    @GetMapping
    suspend fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "0") size: Int,
        @Parameter(schema = Schema(type = "string", format = "date")) @RequestParam(required = false) from: String?,
        @Parameter(schema = Schema(type = "string", format = "date")) @RequestParam(required = false) to: String?,
        @RequestParam(required = false) sort: String?,
    ): PageResponse<PostResponse> {
        val order = Sort.parse(sort, PostSort.FIELDS, default = Sort.desc(PostSort.CREATED_AT))
        return PageResponse.from(
            boardQueryUseCase.listPosts(PageQuery.of(page, size), DateRange.parse(from, to), order),
            PostResponse::from,
        )
    }

    @Operation(
        summary = "Search posts",
        description =
            "Best match first, over titles and bodies. q is 1 to 100 characters; size 0 means 20, size <= 100, " +
                "only the first 1000 results can be paged; from/to are inclusive UTC dates. 503 when search is off or the engine is down.",
    )
    @GetMapping("/search")
    suspend fun search(
        request: ServerHttpRequest,
        @Parameter(required = true) @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "0") size: Int,
        @Parameter(schema = Schema(type = "string", format = "date")) @RequestParam(required = false) from: String?,
        @Parameter(schema = Schema(type = "string", format = "date")) @RequestParam(required = false) to: String?,
    ): PageResponse<PostResponse> {
        // Matching decodes the path; the edge's search rate limit sees it raw, so only the plain spelling is served.
        if (request.path.value() != SEARCH_PATH) throw DomainException(ErrorCode.NOT_FOUND, "Not found")
        return PageResponse.from(
            searchUseCase.search(SearchText.parse(q.orEmpty()), PageQuery.of(page, size), DateRange.parse(from, to)),
            PostResponse::from,
        )
    }

    @Operation(summary = "Get a post", description = "404 when the post does not exist, was deleted or is hidden.")
    @GetMapping("/{postId}")
    suspend fun get(
        @PathVariable postId: String,
    ): PostResponse = PostResponse.from(boardQueryUseCase.getPost(postId))

    @Operation(summary = "Create a post")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @PostMapping
    suspend fun create(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @Valid @RequestBody req: PostCreateRequest,
    ): ResponseEntity<PostResponse> {
        val postId = postUseCase.create(member(userId), req.title, req.content)
        return ResponseEntity.status(HttpStatus.CREATED).body(PostResponse.from(boardQueryUseCase.getPost(postId)))
    }

    @Operation(summary = "Update a post", description = "Author only.")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @PutMapping("/{postId}")
    suspend fun update(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @PathVariable postId: String,
        @Valid @RequestBody req: PostCreateRequest,
    ): PostResponse {
        postUseCase.update(postId, member(userId), req.title, req.content)
        return PostResponse.from(boardQueryUseCase.getPost(postId))
    }

    @Operation(
        summary = "Delete a post",
        description =
            "Author only; its comments go with it. " +
                "403 for a withdrawn member, 503 when the member check does not answer.",
    )
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @DeleteMapping("/{postId}")
    suspend fun delete(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @PathVariable postId: String,
    ): ResponseEntity<Unit> {
        postUseCase.delete(postId, member(userId))
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "List comments",
        description =
            "Sorted by createdAt: `createdAt,asc` (default) or `createdAt,desc`. " +
                "Same paging rules as posts; 404 when the post does not exist.",
    )
    @GetMapping("/{postId}/comments")
    suspend fun comments(
        @PathVariable postId: String,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "0") size: Int,
        @RequestParam(required = false) sort: String?,
    ): PageResponse<CommentResponse> {
        val order = Sort.parse(sort, CommentSort.FIELDS, default = Sort.asc(CommentSort.CREATED_AT))
        return PageResponse.from(boardQueryUseCase.listComments(postId, PageQuery.of(page, size), order), CommentResponse::from)
    }

    @Operation(summary = "Add a comment")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @PostMapping("/{postId}/comments")
    suspend fun addComment(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @PathVariable postId: String,
        @Valid @RequestBody req: CommentCreateRequest,
    ): ResponseEntity<CommentResponse> {
        val commentId = commentUseCase.addComment(postId, member(userId), req.body)
        return ResponseEntity.status(HttpStatus.CREATED).body(CommentResponse.from(boardQueryUseCase.getComment(commentId)))
    }

    @Operation(
        summary = "Delete a comment",
        description =
            "Author only. 404 unless the comment is on that post. " +
                "403 for a withdrawn member, 503 when the member check does not answer.",
    )
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @DeleteMapping("/{postId}/comments/{commentId}")
    suspend fun deleteComment(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @PathVariable postId: String,
        @PathVariable commentId: String,
    ): ResponseEntity<Unit> {
        commentUseCase.deleteComment(postId, commentId, member(userId))
        return ResponseEntity.noContent().build()
    }

    // The edge sets x-user-id only for a verified token, so its absence means an anonymous caller.
    private fun member(userId: String?): String =
        userId?.takeIf { it.isNotBlank() } ?: throw DomainException(ErrorCode.UNAUTHORIZED, "Sign in required")

    private companion object {
        const val SEARCH_PATH = "/api/v1/posts/search"
    }
}
