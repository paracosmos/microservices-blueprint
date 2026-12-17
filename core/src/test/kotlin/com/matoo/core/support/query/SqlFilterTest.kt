package com.matoo.core.support.query

import com.matoo.core.support.exception.DomainException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SqlFilterTest {
    @Test
    fun `wildcards in a search text match themselves`() {
        assertEquals("%50!% a!_b!!%", LikePattern.containing(SearchText.parse("50% A_B!")))
    }

    @Test
    fun `conditions are joined and their values bound`() {
        assertEquals("", SqlFilter().within("created_at", DateRange.ALL).where())
        val filter =
            SqlFilter()
                .within("created_at", DateRange.parse("2026-12-01", "2026-12-01"))
                .containing(SearchText.parse("x' or 1=1"), "email", "nickname")
        assertEquals(
            " where created_at >= :rangeStart and created_at < :rangeEnd" +
                " and (lower(email) like :searchText escape '!' or lower(nickname) like :searchText escape '!')",
            filter.where(),
        )
        assertEquals("2026-12-02T00:00Z", filter.values.getValue("rangeEnd").toString())
    }

    @Test
    fun `a choice outside the list names the list`() {
        val choices = mapOf("active" to 1, "suspended" to 2)
        assertEquals(2, oneOf("status", "suspended", choices))
        assertNull(oneOf("status", "", choices))
        val refused = assertFailsWith<DomainException> { oneOf("status", "gone", choices) }
        assertEquals("status must be one of: active, suspended", refused.message)
    }
}
