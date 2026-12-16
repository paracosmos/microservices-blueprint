package com.matoo.auth.adapter.out.oauth

import com.matoo.core.support.exception.DomainException
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RedirectUrisTest {
    private val redirects = RedirectUris(" https://app.example.com/cb , app.example:/oauth ,")

    @Test
    fun `the first entry is the default`() {
        assertEquals("https://app.example.com/cb", redirects.resolve(null))
    }

    @Test
    fun `a listed entry is allowed`() {
        assertEquals("app.example:/oauth", redirects.resolve("app.example:/oauth"))
    }

    @Test
    fun `only an exact match is allowed`() {
        for (other in listOf("https://app.example.com/cb/", "https://app.example.com", "https://evil.example/cb")) {
            assertFailsWith<DomainException>(other) { redirects.resolve(other) }
        }
    }

    @Test
    fun `a blank list counts as unset`() {
        assertEquals("", RedirectUris(" , ").toString())
    }
}
