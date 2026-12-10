package com.matoo.board.adapter.out.persistence.outbox

import com.matoo.board.application.model.OutboxEvent
import com.matoo.core.event.dto.UserEventTopic
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.test.context.ActiveProfiles
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals

/** Outbox queries against the shared test database (application-test.yml). */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class OutboxPersistenceAdapterTest {
    @Autowired
    lateinit var repository: OutboxJpaRepository

    private val adapter by lazy { OutboxPersistenceAdapter(repository) }

    private fun event(
        id: String,
        createdAt: Instant,
    ) = OutboxEvent(id = id, eventType = UserEventTopic.COMMENT_CREATED.value, body = "{}", createdAt = createdAt)

    @Test
    fun `pending returns unpublished rows oldest first and skips published ones`() {
        val now = Instant.now()
        adapter.append(event("b", now))
        adapter.append(event("a", now.minusSeconds(5)))
        adapter.append(event("c", now.plusSeconds(5)))

        adapter.markPublished(listOf("b"), now)

        assertEquals(listOf("a", "c"), adapter.pending(10).map { it.id })
        assertEquals(listOf("a"), adapter.pending(1).map { it.id })
    }

    @Test
    fun `purge deletes rows published before the cutoff, at most the limit`() {
        val now = Instant.now()
        listOf("x", "y", "z", "fresh").forEach { adapter.append(event(it, now)) }
        adapter.markPublished(listOf("x", "y", "z"), now.minus(Duration.ofDays(8)))
        adapter.markPublished(listOf("fresh"), now)

        val cutoff = now.minus(Duration.ofDays(7))
        assertEquals(2, adapter.purgePublishedBefore(cutoff, 2))
        assertEquals(1, adapter.purgePublishedBefore(cutoff, 2))
        assertEquals(0, adapter.purgePublishedBefore(cutoff, 2))
        assertEquals(1, repository.count())
    }
}
