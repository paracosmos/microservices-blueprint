package com.matoo.user.adapter.out.persistence.terms

import com.matoo.core.support.query.PageQuery
import com.matoo.user.adapter.out.persistence.user.UserEntity
import com.matoo.user.adapter.out.persistence.user.UserJpaRepository
import com.matoo.user.application.model.ConsentEntry
import com.matoo.user.application.model.TermsTranslation
import com.matoo.user.domain.model.SupportedLocale.EN
import com.matoo.user.domain.model.SupportedLocale.KO
import com.matoo.user.domain.model.terms.ConsentAction
import com.matoo.user.domain.model.terms.TermsKind
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.test.context.ActiveProfiles
import tools.jackson.databind.ObjectMapper
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Terms queries and the consent history on H2 (shared `test` profile). */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Import(TermsPersistenceAdapter::class)
class TermsPersistenceAdapterTest {
    @TestConfiguration
    class ObjectMapperTestConfig {
        @Bean
        fun objectMapper(): ObjectMapper = ObjectMapper()
    }

    @Autowired
    lateinit var adapter: TermsPersistenceAdapter

    @Autowired
    lateinit var terms: TermsJpaRepository

    @Autowired
    lateinit var users: UserJpaRepository

    @Autowired
    lateinit var em: TestEntityManager

    private val t0 = Instant.parse("2026-01-01T00:00:00Z")

    private fun publish(
        id: String,
        kind: String,
        effectiveAt: Instant,
    ) = terms.saveAndFlush(TermsEntity(id, kind, id, "title", "body", null, true, effectiveAt, t0))

    @Test
    fun `newest started version per kind, latest answer per terms and paged history`() {
        publish("tos-1", "TOS", t0)
        publish("tos-2", "TOS", t0.plusSeconds(60))
        publish("tos-3", "TOS", t0.plusSeconds(3600))
        publish("prv-1", "PRIVACY", t0)
        val now = t0.plusSeconds(120)
        assertEquals(listOf("tos-2", "prv-1"), adapter.inEffect(now, KO).map { it.id }.sortedDescending())

        adapter.append(
            "u-1",
            0,
            listOf(ConsentEntry("tos-2", ConsentAction.AGREED, KO), ConsentEntry("prv-1", ConsentAction.AGREED, KO)),
            now,
        )
        adapter.append("u-1", adapter.lastSeq("u-1"), listOf(ConsentEntry("prv-1", ConsentAction.WITHDRAWN, KO)), now)
        assertEquals(3, adapter.lastSeq("u-1"))

        val latest = adapter.latestConsents("u-1", listOf("tos-2", "prv-1")).associate { it.termsId to it.action }
        assertEquals(mapOf("tos-2" to ConsentAction.AGREED, "prv-1" to ConsentAction.WITHDRAWN), latest)
        val (page, total) = adapter.history("u-1", PageQuery.of(1, 2))
        assertEquals(3, total)
        assertEquals(listOf(ConsentAction.AGREED), page.map { it.action })
        assertEquals(emptyList(), adapter.latestConsents("u-1", emptyList()))
    }

    @Test
    fun `translated versions are read in the language, the others in the original`() {
        publish("tos-1", "TOS", t0)
        publish("tos-2", "TOS", t0.plusSeconds(60))
        val english = TermsTranslation("tos-1", EN, "Terms", "text", t0)
        adapter.insertTranslation(english)
        assertEquals(listOf(KO to "title", EN to "Terms"), adapter.versions(TermsKind.TOS, EN).map { it.locale to it.title })
        assertEquals(listOf(KO, KO), adapter.versions(TermsKind.TOS, KO).map { it.locale })
        assertEquals(listOf(emptyList(), listOf(EN)), adapter.page(null, PageQuery.of()).items.map { it.translations })
        assertEquals(listOf(true, false), listOf("tos-1", "tos-2").map { adapter.hasTranslation(it, EN) })

        assertFailsWith<DataIntegrityViolationException> { adapter.insertTranslation(english.copy(title = "other")) }
    }

    @Test
    fun `a taken entry number is refused`() {
        publish("tos-1", "TOS", t0)
        adapter.append("u-1", 0, listOf(ConsentEntry("tos-1", ConsentAction.AGREED, KO)), t0)
        assertFailsWith<DataIntegrityViolationException> {
            adapter.append("u-1", 0, listOf(ConsentEntry("tos-1", ConsentAction.WITHDRAWN, KO)), t0)
        }
    }

    @Test
    fun `password update needs the hash it checked and stamps the change`() {
        users.saveAndFlush(UserEntity(userId = "u-1", email = "a@example.com", name = "member", password = "enc:old", createdAt = t0))
        assertEquals(0, users.updatePassword("u-1", "enc:other", "enc:new", t0))
        assertNull(users.findById("u-1").get().passwordChangedAt)
        assertEquals(1, users.updatePassword("u-1", "enc:old", "enc:new", t0))
        val row = users.findById("u-1").get()
        assertEquals("enc:new", row.password)
        assertNotNull(row.passwordChangedAt)

        // A full-row save of a stale copy leaves the password alone.
        users.saveAndFlush(UserEntity(userId = "u-1", email = "a@example.com", name = "kim", password = "enc:old", createdAt = t0))
        em.clear()
        assertEquals("enc:new", users.findById("u-1").get().password)
        assertEquals(1, users.rehashPassword("u-1", "enc:new", "enc:newer"))
        assertEquals(t0, users.findById("u-1").get().passwordChangedAt)
    }
}
