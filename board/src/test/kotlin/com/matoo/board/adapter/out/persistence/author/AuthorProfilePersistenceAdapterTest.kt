package com.matoo.board.adapter.out.persistence.author

import com.matoo.board.application.model.AuthorSnapshot
import com.matoo.core.event.dto.MemberStatus
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The author copy against the shared test database (application-test.yml). */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class AuthorProfilePersistenceAdapterTest {
    @Autowired
    lateinit var repository: MemberProfileJpaRepository

    private val adapter by lazy { AuthorProfilePersistenceAdapter(repository) }

    private fun stored(userId: String) = repository.findById(userId).orElseThrow().let { Triple(it.nickname, it.status, it.version) }

    @Test
    fun `the newest version wins and repeats or older ones change nothing`() {
        assertTrue(adapter.apply(AuthorSnapshot("u-1", "kim", MemberStatus.ACTIVE, 2)))
        assertFalse(adapter.apply(AuthorSnapshot("u-1", "old", MemberStatus.ACTIVE, 1)), "older")
        assertFalse(adapter.apply(AuthorSnapshot("u-1", "kim", MemberStatus.ACTIVE, 2)), "repeated")
        assertEquals(Triple("kim", "active", 2L), stored("u-1"))

        assertTrue(adapter.apply(AuthorSnapshot("u-1", "lee", MemberStatus.ACTIVE, 3)))
        assertEquals(Triple("lee", "active", 3L), stored("u-1"))
    }

    @Test
    fun `a purge clears the nickname and a withdrawal keeps the status`() {
        adapter.apply(AuthorSnapshot("w", "kim", MemberStatus.WITHDRAWN, 1))
        adapter.apply(AuthorSnapshot("d", "lee", MemberStatus.ACTIVE, 1))
        adapter.apply(AuthorSnapshot("d", null, MemberStatus.DELETED, 2))

        assertEquals(Triple("kim", "withdrawn", 1L), stored("w"))
        assertEquals(Triple(null, "deleted", 2L), stored("d"))
    }
}
