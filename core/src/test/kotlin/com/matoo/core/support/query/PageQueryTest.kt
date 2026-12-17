package com.matoo.core.support.query

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals

class PageQueryTest {
    @Test
    fun `size 0 means the default`() {
        assertEquals(PageQuery.DEFAULT_SIZE, PageQuery.of().limit)
    }

    @Test
    fun `the offset counts the items before the page`() {
        assertEquals(100_000L, PageQuery.of(1_000, 100).offset)
        assertEquals(40L, PageQuery.of(2, 0).offset)
    }

    @Test
    fun `a page or size out of range is 400`() {
        for ((page, size, message) in listOf(
            Triple(-1, 0, "page must be between 0 and 1000"),
            Triple(1_001, 0, "page must be between 0 and 1000"),
            Triple(0, -1, "size must be between 0 and 100"),
            Triple(0, 101, "size must be between 0 and 100"),
        )) {
            val e = assertThrows<DomainException> { PageQuery.of(page, size) }

            assertEquals(ErrorCode.BAD_REQUEST, e.errorCode)
            assertEquals(message, e.message)
        }
    }
}
