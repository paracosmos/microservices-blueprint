package com.matoo.board.adapter.`in`.web

import com.matoo.board.adapter.`in`.web.dto.CommentCreateRequest
import com.matoo.board.adapter.`in`.web.dto.CommentResponse
import com.matoo.board.adapter.`in`.web.dto.PageResponse
import com.matoo.board.adapter.`in`.web.dto.PostCreateRequest
import com.matoo.board.adapter.`in`.web.dto.PostResponse
import com.matoo.board.application.port.`in`.AuthorUseCase
import com.matoo.board.application.port.`in`.BoardQueryUseCase
import com.matoo.board.application.port.`in`.CommentUseCase
import com.matoo.board.application.port.`in`.PostSearchUseCase
import com.matoo.board.application.port.`in`.PostUseCase
import com.matoo.board.domain.model.Post
import com.matoo.board.infrastructure.config.OpenApiConfig
import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.query.DateRange
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.format.annotation.DateTimeFormat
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
import java.time.LocalDate

/** Posts and comments: reads are public, writes need a member, and a post is deleted or edited only by its author. */
@Tag(name = "Posts", description = "Posts and comments: reads are public, writes need a signed-in member")
@Validated
@RestController
@RequestMapping("/api/v1/posts")
class PostController(
    private val boardQueryUseCase: BoardQueryUseCase,
    private val postUseCase: PostUseCase,
    private val commentUseCase: CommentUseCase,
    private val authorUseCase: AuthorUseCase,
    private val searchUseCase: PostSearchUseCase,
) {
    @Operation(
        summary = "List posts",
        description = "Newest first. size 0 means 20, size <= 100, page <= 1000; from/to are inclusive UTC dates.",
    )
    @GetMapping
    suspend fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "0") size: Int,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
    ): PageResponse<PostResponse> {
        val range = if (from == null && to == null) null else DateRange(from, to, CREATED_LABEL)
        val posts = boardQueryUseCase.listPosts(page, size, range)
        val names = authorUseCase.nicknames(posts.items.map { it.userId })
        return PageResponse.from(posts) { PostResponse.from(it, names) }
    }

    @Operation(
        summary = "Search posts",
        description =
            "Best match first, over titles and bodies. q is 1 to 100 characters; size 0 means 20, size <= 100, " +
                "only the first 1000 results can be paged. 503 when search is off or the engine is down.",
    )
    @GetMapping("/search")
    suspend fun search(
        request: ServerHttpRequest,
        @RequestParam q: String,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "0") size: Int,
    ): PageResponse<PostResponse> {
        // Matching decodes the path; the edge's search rate limit sees it raw, so only the plain spelling is served.
        if (request.path.value() != SEARCH_PATH) throw DomainException(ErrorCode.NOT_FOUND, "Not found")
        val posts = searchUseCase.search(q, page, size)
        val names = authorUseCase.nicknames(posts.items.map { it.userId })
        return PageResponse.from(posts) { PostResponse.from(it, names) }
    }

    @Operation(summary = "Get a post", description = "404 when the post does not exist or was deleted.")
    @GetMapping("/{postId}")
    suspend fun get(
        @PathVariable postId: String,
    ): PostResponse = withNickname(boardQueryUseCase.getPost(postId))

    @Operation(summary = "Create a post")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @PostMapping
    suspend fun create(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @Valid @RequestBody req: PostCreateRequest,
    ): ResponseEntity<PostResponse> {
        val post = postUseCase.create(member(userId), req.title, req.content)
        return ResponseEntity.status(HttpStatus.CREATED).body(withNickname(post))
    }

    @Operation(summary = "Update a post", description = "Author only.")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @PutMapping("/{postId}")
    suspend fun update(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @PathVariable postId: String,
        @Valid @RequestBody req: PostCreateRequest,
    ): PostResponse = withNickname(postUseCase.update(postId, member(userId), req.title, req.content))

    @Operation(summary = "Delete a post", description = "Author only; its comments go with it.")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @DeleteMapping("/{postId}")
    suspend fun delete(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @PathVariable postId: String,
    ): ResponseEntity<Unit> {
        postUseCase.delete(postId, member(userId))
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "List comments", description = "Oldest first, same paging rules as posts; 404 when the post does not exist.")
    @GetMapping("/{postId}/comments")
    suspend fun comments(
        @PathVariable postId: String,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "0") size: Int,
    ): PageResponse<CommentResponse> {
        val comments = boardQueryUseCase.listComments(postId, page, size)
        val names = authorUseCase.nicknames(comments.items.map { it.userId })
        return PageResponse.from(comments) { CommentResponse.from(it, names) }
    }

    @Operation(summary = "Add a comment")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @PostMapping("/{postId}/comments")
    suspend fun addComment(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @PathVariable postId: String,
        @Valid @RequestBody req: CommentCreateRequest,
    ): ResponseEntity<CommentResponse> {
        val comment = commentUseCase.addComment(postId, member(userId), req.body)
        val names = authorUseCase.nicknames(listOf(comment.userId))
        return ResponseEntity.status(HttpStatus.CREATED).body(CommentResponse.from(comment, names))
    }

    private suspend fun withNickname(post: Post): PostResponse = PostResponse.from(post, authorUseCase.nicknames(listOf(post.userId)))

    // The edge sets x-user-id only for a verified token, so its absence means an anonymous caller.
    private fun member(userId: String?): String =
        userId?.takeIf { it.isNotBlank() } ?: throw DomainException(ErrorCode.UNAUTHORIZED, "Sign in required")

    private companion object {
        const val CREATED_LABEL = "작성일"
        const val SEARCH_PATH = "/api/v1/posts/search"
    }
}
