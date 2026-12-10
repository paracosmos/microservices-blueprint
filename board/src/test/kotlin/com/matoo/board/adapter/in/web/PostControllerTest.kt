package com.matoo.board.adapter.`in`.web

import com.matoo.board.adapter.`in`.web.dto.CommentCreateRequest
import com.matoo.board.adapter.`in`.web.dto.PostCreateRequest
import com.matoo.board.application.model.Page
import com.matoo.board.application.port.`in`.BoardQueryUseCase
import com.matoo.board.application.port.`in`.CommentUseCase
import com.matoo.board.application.port.`in`.PostUseCase
import com.matoo.board.domain.model.Comment
import com.matoo.board.domain.model.Post
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.query.DateRange
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.assertThrows
import org.springframework.http.HttpStatus
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The HTTP shape follows the Rust board: 201 on create, 204 on delete, 401 without a member, epoch-ms times. */
class PostControllerTest {
    private val at = Instant.ofEpochMilli(1_700_000_000_000)
    private val post = Post(postId = "p-1", userId = "u-1", title = "t", content = "c", createdAt = at)
    private var lastRange: DateRange? = null

    private val queries =
        object : BoardQueryUseCase {
            override suspend fun listPosts(
                page: Int,
                size: Int,
                createdAt: DateRange?,
            ): Page<Post> = Page(listOf(post), page, 20, 1).also { lastRange = createdAt }

            override suspend fun getPost(postId: String): Post = post

            override suspend fun listComments(
                postId: String,
                page: Int,
                size: Int,
            ): Page<Comment> = Page(emptyList(), page, 20, 0)
        }

    private val posts =
        object : PostUseCase {
            override suspend fun create(
                userId: String,
                title: String,
                content: String,
            ) = post.copy(userId = userId)

            override suspend fun update(
                postId: String,
                userId: String,
                title: String,
                content: String,
            ) = post.copy(title = title)

            override suspend fun delete(
                postId: String,
                userId: String,
            ) = Unit
        }

    private val comments =
        CommentUseCase { postId, userId, content -> Comment("c-1", postId, userId, content, at) }

    private val controller = PostController(queries, posts, comments)

    @Test
    fun `reads map to the Rust response shape`() =
        runBlocking {
            val list = controller.list(0, 0, null, null)
            assertEquals(1L, list.totalElements)
            assertEquals("u-1", list.items.single().authorId)
            assertEquals(1_700_000_000_000, list.items.single().createdAt)
            assertNull(lastRange)

            controller.list(0, 0, LocalDate.of(2026, 1, 1), null)
            assertEquals(LocalDate.of(2026, 1, 1), lastRange?.from)

            assertEquals("p-1", controller.get("p-1").id)
            assertEquals(0L, controller.comments("p-1", 0, 0).totalElements)
        }

    @Test
    fun `writes return 201, 200 and 204 for a member`() =
        runBlocking {
            val created = controller.create("u-2", PostCreateRequest("t", "c"))
            assertEquals(HttpStatus.CREATED, created.statusCode)
            assertEquals("u-2", created.body?.authorId)

            assertEquals("new", controller.update("u-1", "p-1", PostCreateRequest("new", "c")).title)
            assertEquals(HttpStatus.NO_CONTENT, controller.delete("u-1", "p-1").statusCode)

            val comment = controller.addComment("u-2", "p-1", CommentCreateRequest("nice"))
            assertEquals(HttpStatus.CREATED, comment.statusCode)
            assertEquals("nice", comment.body?.body)
        }

    @Test
    fun `writes without a member are 401`() {
        listOf<suspend () -> Any>(
            { controller.create(null, PostCreateRequest("t", "c")) },
            { controller.update(" ", "p-1", PostCreateRequest("t", "c")) },
            { controller.delete(null, "p-1") },
            { controller.addComment(null, "p-1", CommentCreateRequest("x")) },
        ).forEach { call ->
            val e = assertThrows<DomainException> { runBlocking { call() } }
            assertEquals(ErrorCode.UNAUTHORIZED, e.errorCode)
        }
    }
}
