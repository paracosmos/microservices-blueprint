package com.matoo.user.adapter.`in`.web

import com.matoo.core.audit.AuditEntry
import com.matoo.core.audit.AuditFilter
import com.matoo.core.audit.Reason
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.user.application.model.AdminMember
import com.matoo.user.application.model.MemberFilter
import com.matoo.user.application.model.MemberSort
import com.matoo.user.application.model.MemberStatus
import com.matoo.user.application.port.`in`.AdminMemberUseCase
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import java.time.Instant
import kotlin.test.assertEquals

/** The administrators' API shape shared with the Rust service, and the filter for suspended members. */
class AdminMemberControllerTest {
    private val at = Instant.parse("2026-12-10T12:00:00Z")

    private inner class Members : AdminMemberUseCase {
        val calls = mutableListOf<String>()
        var filter: MemberFilter? = null

        override suspend fun search(
            actorId: String,
            filter: MemberFilter,
            page: PageQuery,
            sort: Sort<MemberSort>,
        ): Page<AdminMember> {
            this.filter = filter
            return Page(listOf(get(actorId, "m")), page, 1)
        }

        override suspend fun get(
            actorId: String,
            id: String,
        ) = AdminMember(id, "kim@example.com", "kim", null, true, at, suspendedAt = at)

        override suspend fun suspend(
            actorId: String,
            id: String,
            reason: Reason,
        ) = record("suspend", actorId, id, reason)

        override suspend fun unsuspend(
            actorId: String,
            id: String,
            reason: Reason,
        ) = record("unsuspend", actorId, id, reason)

        override suspend fun withdraw(
            actorId: String,
            id: String,
            reason: Reason,
        ) = record("withdraw", actorId, id, reason)

        private fun record(
            what: String,
            actorId: String,
            id: String,
            reason: Reason,
        ) {
            calls += "$what $actorId $id ${reason.value}"
        }

        override suspend fun audit(
            actorId: String,
            filter: AuditFilter,
            page: PageQuery,
        ): Page<AuditEntry> {
            assertEquals(listOf(null, "m", null), listOf(filter.actorId, filter.targetId, filter.action))
            return Page(listOf(AuditEntry(actorId, "member.suspend", "m", mapOf("reason" to "spam"), "e", at)), page, 1)
        }

        override suspend fun isSuspended(id: String): Boolean {
            check(id != "down") { "database down" }
            return id == "suspended"
        }
    }

    private val members = Members()
    private val client =
        WebTestClient
            .bindToController(AdminMemberController(members), AdminMemberAuditController(members))
            .controllerAdvice(GlobalExceptionHandler())
            .webFilter<WebTestClient.ControllerSpec>(SuspendedMemberFilter(members))
            .build()

    private fun post(
        path: String,
        body: String,
        userId: String? = "root",
        role: String? = "admin",
    ) = client
        .post()
        .uri("/api/v1/admin/members/$path")
        .headers { headers ->
            userId?.let { headers.set("X-User-Id", it) }
            role?.let { headers.set("X-User-Role", it) }
        }.contentType(MediaType.APPLICATION_JSON)
        .bodyValue(body)
        .exchange()

    @Test
    fun `search answers a page and refuses a filter it does not know`() {
        post("search", """{"q":"kim","status":"suspended","role":"admin","from":"2026-12-01","sort":"createdAt,asc"}""")
            .expectStatus()
            .isOk
            .expectBody()
            .json(
                """{"items":[{"id":"m","email":"kim@example.com","nickname":"kim","role":null,"status":"suspended",
                    "emailVerified":true,"createdAt":"2026-12-10T12:00:00Z","suspendedAt":"2026-12-10T12:00:00Z",
                    "withdrawnAt":null}],"page":0,"size":20,"totalElements":1}""",
            )
        assertEquals(MemberStatus.SUSPENDED to "admin", members.filter?.let { it.status to it.role })
        post("search", "{}").expectStatus().isOk
        for ((body, detail) in mapOf(
            """{"status":"gone"}""" to "status must be one of: active, suspended, withdrawn",
            """{"role":"owner"}""" to "role must be one of: admin",
            """{"size":101}""" to "size must be between 0 and 100",
            """{"q":"  "}""" to "q must be 1 to 100 characters",
        )) {
            post("search", body)
                .expectStatus()
                .isBadRequest
                .expectBody()
                .jsonPath("$.detail")
                .isEqualTo(detail)
        }
    }

    @Test
    fun `a change needs an admin and a reason`() {
        for (change in listOf("suspend", "unsuspend", "withdraw")) {
            post("m/$change", """{"reason":" spam "}""").expectStatus().isNoContent
            assertEquals("$change root m spam", members.calls.removeLast())
            post("m/$change", """{"reason":" "}""").expectStatus().isBadRequest
            post("m/$change", "{}").expectStatus().isBadRequest
            post("m/$change", """{"reason":"spam"}""", role = null).expectStatus().isForbidden
            post("m/$change", """{"reason":"spam"}""", userId = null).expectStatus().isUnauthorized
        }
        assertEquals(emptyList(), members.calls)
    }

    @Test
    fun `the audit log shows the detail as an object`() {
        client
            .get()
            .uri("/api/v1/admin/audit/members?targetId=m&actorId=")
            .header("X-User-Id", "root")
            .header("X-User-Role", "admin")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .json(
                """{"items":[{"id":"e","actorId":"root","action":"member.suspend","targetType":"member","targetId":"m",
                    "detail":{"reason":"spam"},"createdAt":"2026-12-10T12:00:00Z"}],"page":0,"size":20,"totalElements":1}""",
            )
    }

    @Test
    fun `a suspended member's token is refused on every path`() {
        post("search", "{}", userId = "suspended")
            .expectStatus()
            .isForbidden
            .expectHeader()
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .expectBody()
            .jsonPath("$.detail")
            .isEqualTo("the account is suspended")
            .jsonPath("$.status")
            .isEqualTo(403)
        post("search", "{}", userId = "down").expectStatus().isEqualTo(503)
    }
}
