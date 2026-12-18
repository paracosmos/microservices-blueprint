package com.matoo.board.adapter.`in`.web

import com.matoo.board.adapter.`in`.web.dto.LikedPostsResponse
import com.matoo.board.application.port.`in`.BoardQueryUseCase
import com.matoo.board.application.port.`in`.PostLikeUseCase
import com.matoo.board.infrastructure.config.OpenApiConfig
import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** A member's likes: liking and taking back run a command; which posts the member likes is a query. */
@Tag(name = "Posts", description = "Posts and comments: reads are public, writes need a signed-in member")
@RestController
@RequestMapping("/api/v1")
class LikeController(
    private val boardQueryUseCase: BoardQueryUseCase,
    private val postLikeUseCase: PostLikeUseCase,
) {
    @Operation(
        summary = "Like a post",
        description =
            "Idempotent: liking a liked post changes nothing. 404 when the post does not exist, was deleted or is hidden. " +
                "403 for a withdrawn member; 503 when the member check does not answer, or with Retry-After while the post is busy.",
    )
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @PutMapping("/posts/{postId}/like")
    suspend fun like(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @PathVariable postId: String,
    ): ResponseEntity<Unit> {
        postLikeUseCase.like(postId, member(userId))
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "Take back a like",
        description =
            "Idempotent: taking back a like that is not there changes nothing; works on a post hidden since. " +
                "404 when there is no like to take back and no such post. 403 and 503 as for a like.",
    )
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @DeleteMapping("/posts/{postId}/like")
    suspend fun unlike(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @PathVariable postId: String,
    ): ResponseEntity<Unit> {
        postLikeUseCase.unlike(postId, member(userId))
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "Which posts the member likes",
        description = "Of the given posts, in the order asked. 400 without an id or with more than 50. Answered privately.",
    )
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @GetMapping("/me/likes")
    suspend fun liked(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @Parameter(description = "Post ids separated by commas, at most 50") @RequestParam(required = false) postIds: String?,
    ): LikedPostsResponse {
        val asked = postIds.orEmpty().split(',').map(String::trim)
        return LikedPostsResponse(boardQueryUseCase.likedPosts(member(userId), asked))
    }

    // The edge sets x-user-id only for a verified token, so its absence means an anonymous caller.
    private fun member(userId: String?): String =
        userId?.takeIf { it.isNotBlank() } ?: throw DomainException(ErrorCode.UNAUTHORIZED, "Sign in required")
}
