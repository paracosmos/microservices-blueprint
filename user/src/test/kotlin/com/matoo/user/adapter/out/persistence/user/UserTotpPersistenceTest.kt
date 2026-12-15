package com.matoo.user.adapter.out.persistence.user

import com.matoo.user.application.model.SealedTotp
import com.matoo.user.application.model.TotpSecret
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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The second-factor columns and recovery codes, on H2 through the native queries. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class UserTotpPersistenceTest {
    @TestConfiguration
    class ObjectMapperTestConfig {
        @Bean
        fun objectMapper(): ObjectMapper = ObjectMapper()
    }

    @Autowired
    lateinit var users: UserJpaRepository

    @Autowired
    lateinit var totpRepository: UserTotpJpaRepository

    @Autowired
    lateinit var codes: MfaRecoveryCodeJpaRepository

    private val adapter by lazy { UserTotpPersistenceAdapter(users, totpRepository, codes) }

    private fun member(userId: String) {
        users.save(UserEntity(userId = userId, email = "$userId@example.com", name = "m-$userId", createdAt = Instant.now()))
        users.flush()
    }

    private val stored = TotpSecret("A".repeat(64), 1)
    private val hashes = (0..2).map { "%064d".format(it) }

    @Test
    fun `turning TOTP on stores the secret, its key version and the first step`() {
        member("kim")
        assertNull(adapter.find("kim")!!.secret)
        assertTrue(adapter.enable("kim", stored, 100))
        adapter.replaceRecoveryCodes("kim", hashes)
        assertFalse(adapter.enable("kim", stored, 100), "already on")
        val record = adapter.find("kim")!!
        assertEquals(stored, record.secret)
        assertEquals(3, record.recoveryCodesLeft)
        assertNull(adapter.find("nobody"))
    }

    @Test
    fun `a step works once and never one at or before the last`() {
        member("kim")
        assertFalse(adapter.spendStep("kim", 1), "off")
        adapter.enable("kim", stored, 100)
        assertFalse(adapter.spendStep("kim", 100))
        assertFalse(adapter.spendStep("kim", 99))
        assertTrue(adapter.spendStep("kim", 101))
        assertFalse(adapter.spendStep("kim", 101))
    }

    @Test
    fun `a recovery code works once and new codes replace the old`() {
        member("kim")
        adapter.enable("kim", stored, 1)
        adapter.replaceRecoveryCodes("kim", hashes)
        assertTrue(adapter.spendRecoveryCode("kim", hashes[0]))
        assertFalse(adapter.spendRecoveryCode("kim", hashes[0]))
        assertFalse(adapter.spendRecoveryCode("other", hashes[1]))
        assertEquals(2, adapter.find("kim")!!.recoveryCodesLeft)
        assertTrue(adapter.lockEnabled("kim"))
        adapter.replaceRecoveryCodes("kim", listOf("f".repeat(64)))
        assertFalse(adapter.spendRecoveryCode("kim", hashes[1]))
        assertEquals(1, adapter.find("kim")!!.recoveryCodesLeft)
    }

    @Test
    fun `older secrets are listed by id and resealed once`() {
        member("a")
        member("b")
        adapter.enable("a", stored, 1)
        adapter.enable("b", TotpSecret("B".repeat(64), 2), 1)
        assertEquals(listOf(SealedTotp("a", stored)), adapter.sealedWithOtherKeys(2, "", 10))
        assertEquals(emptyList(), adapter.sealedWithOtherKeys(2, "a", 10))
        val resealed = TotpSecret("C".repeat(64), 2)
        assertTrue(adapter.reseal("a", stored, resealed))
        assertFalse(adapter.reseal("a", stored, resealed), "changed meanwhile")
        assertEquals(resealed, adapter.find("a")!!.secret)
        assertEquals(emptyList(), adapter.sealedWithOtherKeys(2, "", 10))
    }

    @Test
    fun `turning TOTP off clears every column`() {
        member("kim")
        assertFalse(adapter.disable("kim"), "already off")
        adapter.enable("kim", stored, 5)
        assertTrue(adapter.disable("kim"))
        assertNull(adapter.find("kim")!!.secret)
        assertFalse(adapter.lockEnabled("kim"))
        assertTrue(adapter.enable("kim", stored, 1), "on again from scratch")
        assertTrue(adapter.spendStep("kim", 2))
    }
}
