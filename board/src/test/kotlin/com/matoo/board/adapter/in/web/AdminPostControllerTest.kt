package com.matoo.board.adapter.`in`.web

import com.matoo.board.application.port.`in`.AdminPostUseCase
import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.GlobalExceptionHandler
import org.springframework.test.web.reactive.server.WebTestClient
import kotlin.test.Test
import kotlin.test.assertEquals

class AdminPostControllerTest {
    private val removed = mutableListOf<String>()
    private val admins = mutableListOf<String>()

    private val admin =
        AdminPostUseCase { postId, adminId ->
            admins.add(adminId)
            if (postId != "p-1") throw DomainException(ErrorCode.NOT_FOUND)
            removed.add(postId)
            "author"
        }

    private val client =
        WebTestClient
            .bindToController(AdminPostController(admin))
            .controllerAdvice(GlobalExceptionHandler())
            .build()

    private fun remove(
        postId: String,
        userId: String?,
        role: String?,
    ) = client
        .delete()
        .uri("/api/v1/admin/posts/$postId")
        .headers {
            userId?.let { id -> it.set(TraceConstants.HEADER_USER_ID, id) }
            role?.let { r -> it.set(TraceConstants.HEADER_USER_ROLE, r) }
        }.exchange()

    @Test
    fun `an admin removes any post`() {
        remove("p-1", "a-1", "admin").expectStatus().isNoContent
        assertEquals(listOf("p-1"), removed)
        assertEquals(listOf("a-1"), admins, "the service checks this member")
    }

    @Test
    fun `no token is 401`() {
        remove("p-1", null, "admin").expectStatus().isUnauthorized
        assertEquals(emptyList(), removed)
    }

    @Test
    fun `a member without the admin role is 403, even for a missing post`() {
        remove("p-1", "u-1", null).expectStatus().isForbidden
        remove("missing", "u-1", null).expectStatus().isForbidden
        assertEquals(emptyList(), removed)
        assertEquals(emptyList(), admins, "refused before the service is asked")
    }

    @Test
    fun `a missing post is 404 for an admin`() {
        remove("missing", "a-1", "admin").expectStatus().isNotFound
    }
}
