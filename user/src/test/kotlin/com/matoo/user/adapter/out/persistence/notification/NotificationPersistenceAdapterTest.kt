package com.matoo.user.adapter.out.persistence.notification

import com.matoo.user.domain.model.notification.Notification
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.ActiveProfiles
import tools.jackson.databind.ObjectMapper
import java.time.Instant
import kotlin.test.assertEquals

/** Storing once, the newest-first list and marking as read, on H2. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class NotificationPersistenceAdapterTest {
    // The JPA slice has no Jackson auto-configuration; GlobalExceptionHandler needs an ObjectMapper.
    @TestConfiguration
    class ObjectMapperTestConfig {
        @Bean
        fun objectMapper(): ObjectMapper = ObjectMapper()
    }

    @Autowired
    lateinit var repository: NotificationJpaRepository

    private val adapter by lazy { NotificationPersistenceAdapter(repository) }

    private fun at(seconds: Long): Instant = Instant.ofEpochSecond(1_800_000_000 + seconds)

    private fun notification(
        id: String,
        seconds: Long,
        userId: String = "u1",
    ) = Notification(id, userId, Notification.COMMENT_ON_POST, mapOf("postId" to "p-$id"), at(seconds))

    @Test
    fun `a member's own come newest first and keep the first time they were read`() {
        listOf(notification("a", 1), notification("c", 2), notification("b", 2), notification("x", 3, "u2"))
            .forEach(adapter::insertIfAbsent)
        adapter.insertIfAbsent(notification("a", 9))
        assertEquals(listOf(notification("c", 2), notification("b", 2), notification("a", 1)), adapter.latest("u1", 50))
        assertEquals(listOf("c"), adapter.latest("u1", 1).map { it.id })

        adapter.markRead("u1", listOf("a", "x", "unknown"), at(10))
        adapter.markRead("u1", listOf("a", "b"), at(20))
        adapter.insertIfAbsent(notification("a", 30))
        assertEquals(at(1), adapter.latest("u1", 50).last().createdAt, "a later delivery changes nothing")
        assertEquals(mapOf("c" to null, "b" to at(20), "a" to at(10)), adapter.latest("u1", 50).associate { it.id to it.readAt })
        assertEquals(listOf(null), adapter.latest("u2", 50).map { it.readAt })
    }
}
