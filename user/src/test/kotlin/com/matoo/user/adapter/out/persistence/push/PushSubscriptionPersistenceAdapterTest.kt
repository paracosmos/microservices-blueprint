package com.matoo.user.adapter.out.persistence.push

import com.matoo.user.application.model.PushSubscribeCommand
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.ActiveProfiles
import tools.jackson.databind.ObjectMapper
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Upsert, prune and the latest-first query of the push subscription adapter, on H2. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class PushSubscriptionPersistenceAdapterTest {
    // The JPA slice has no Jackson auto-configuration; GlobalExceptionHandler needs an ObjectMapper.
    @TestConfiguration
    class ObjectMapperTestConfig {
        @Bean
        fun objectMapper(): ObjectMapper = ObjectMapper()
    }

    @Autowired
    lateinit var repository: PushSubscriptionJpaRepository

    @Autowired
    lateinit var em: TestEntityManager

    private val adapter by lazy { PushSubscriptionPersistenceAdapter(repository) }

    private fun sub(
        last: String,
        auth: String = "x",
    ) = PushSubscribeCommand("https://fcm.googleapis.com/fcm/send/$last", "p", auth)

    private fun save(
        user: String,
        last: String,
        keep: Int = 20,
        auth: String = "x",
    ) {
        adapter.upsert(user, sub(last, auth), keep)
        em.flush()
        // Distinct update times keep the latest-first order deterministic.
        Thread.sleep(10)
    }

    private fun active(user: String) = adapter.findActiveByUserId(user, 100).map { it.endpoint.substringAfterLast('/') }

    @Test
    fun `endpoints move between members and the latest come first`() {
        save("a", "one")
        save("a", "two")
        save("a", "one", auth = "y")
        assertEquals(listOf("one", "two"), active("a"))
        assertEquals("y", adapter.findActiveByUserId("a", 1).single().auth)

        adapter.deactivateByEndpoint("b", sub("two").endpoint)
        assertEquals(listOf("one", "two"), active("a"))
        adapter.deactivateByEndpoint("a", sub("two").endpoint)
        assertEquals(listOf("one"), active("a"))

        save("b", "one")
        assertTrue(active("a").isEmpty())
        adapter.deactivateByEndpointGlobal(sub("one").endpoint)
        assertTrue(active("b").isEmpty())
    }

    @Test
    fun `a member keeps the latest subscriptions and the one just saved`() {
        repeat(23) { save("a", "s$it") }
        val rows = repository.findAll().filter { it.userId == "a" }.map { it.endpoint.substringAfterLast('/') }
        assertEquals((3 until 23).map { "s$it" }.toSet(), rows.toSet())
        // Saving an old endpoint again keeps it, even with keep = 1.
        save("a", "s3", keep = 1)
        assertEquals(listOf("s3"), repository.findAll().filter { it.userId == "a" }.map { it.endpoint.substringAfterLast('/') })
    }
}
