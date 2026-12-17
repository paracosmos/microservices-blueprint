package com.matoo.user.application.model

import com.matoo.core.support.exception.DomainException
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TermsDraftTest {
    private val now = Instant.parse("2026-12-10T12:00:00.900Z")
    private val second = Instant.parse("2026-12-10T12:00:00Z")
    private val draft = TermsDraft("TOS", " 2 ", "Terms", "text", null, true, null)

    @Test
    fun `a draft in the limits is a version`() {
        val checked = draft.check(now)
        assertEquals(listOf("2", second, second), listOf(checked.terms.version, checked.terms.effectiveAt, checked.createdAt))
        val longest = draft.copy(content = "가".repeat(50_000), contentUrl = "https://example.com/terms", effectiveAt = second)
        assertEquals("https://example.com/terms", longest.check(now).terms.contentUrl)
        for (url in listOf("https://예시.한국/약관", "https://my_host.example.com:8443?v=2", "HTTPS://example.com")) {
            assertEquals(
                url,
                draft
                    .copy(contentUrl = url)
                    .check(now)
                    .terms.contentUrl,
            )
        }
    }

    @Test
    fun `a draft out of the limits is refused`() {
        val url = "contentUrl must be an https address of at most 500 characters"
        for ((bad, message) in listOf(
            draft.copy(kind = "tos") to "unknown terms kind \"tos\"",
            draft.copy(version = "v".repeat(21)) to "version must be 1 to 20 characters",
            draft.copy(title = " ") to "title must be 1 to 200 characters",
            draft.copy(content = "x".repeat(50_001)) to "content must be 1 to 50000 characters",
            draft.copy(effectiveAt = second.minusSeconds(1)) to "effectiveAt must not be in the past",
            draft.copy(effectiveAt = Instant.parse("2038-01-01T00:00:00Z")) to "effectiveAt must be before 2038",
            draft.copy(contentUrl = "http://example.com") to url,
            draft.copy(contentUrl = "https://") to url,
            draft.copy(contentUrl = "https:///terms") to url,
            draft.copy(contentUrl = "https://example.com/a b") to url,
            draft.copy(contentUrl = "javascript:alert(1)") to url,
            draft.copy(contentUrl = "https://example.com/" + "a".repeat(481)) to url,
        )) {
            assertEquals(message, assertFailsWith<DomainException> { bad.check(now) }.message)
        }
    }
}
