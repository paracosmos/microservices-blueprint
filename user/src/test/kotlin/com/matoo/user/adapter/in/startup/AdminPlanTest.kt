package com.matoo.user.adapter.`in`.startup

import org.junit.jupiter.api.assertThrows
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

class AdminPlanTest {
    private val localDb = "jdbc:postgresql://localhost:5432/user"

    private fun props(
        email: String = "",
        password: String = "",
        seed: Boolean = false,
    ) = AdminProperties(email, password, seed)

    @Test
    fun `nothing unless configured`() {
        listOf("local", "k8s", "fly").forEach { assertEquals(AdminPlan.Nothing, AdminPlan.of(props(), it, localDb)) }
    }

    @Test
    fun `bootstrap needs both values`() {
        assertThrows<IllegalArgumentException> { AdminPlan.of(props(email = "root@example.com"), "fly", null) }
        assertThrows<IllegalArgumentException> { AdminPlan.of(props(password = "long-enough-passphrase"), "fly", null) }
    }

    @Test
    fun `bootstrap checks the email and the password policy`() {
        assertThrows<IllegalArgumentException> { AdminPlan.of(props("root@example.com", "short"), "fly", null) }
        assertThrows<IllegalArgumentException> { AdminPlan.of(props("root@example.com", "a".repeat(129)), "fly", null) }
        assertThrows<IllegalArgumentException> { AdminPlan.of(props("not-an-email", "long-enough-passphrase"), "fly", null) }
        val plan = AdminPlan.of(props(" Root@Example.com ", "a".repeat(15)), "fly", null)
        assertIs<AdminPlan.Bootstrap>(plan)
        assertEquals("root@example.com", plan.email)
    }

    @Test
    fun `the seed is refused outside the local profile`() {
        assertEquals(AdminPlan.LocalSeed, AdminPlan.of(props(seed = true), "local", localDb))
        assertThrows<IllegalArgumentException> { AdminPlan.of(props(seed = true), "k8s", localDb) }
        assertThrows<IllegalArgumentException> { AdminPlan.of(props(seed = true), "fly", localDb) }
    }

    @Test
    fun `the bootstrap pair wins over the seed`() {
        assertIs<AdminPlan.Bootstrap>(AdminPlan.of(props("root@example.com", "long-enough-passphrase", true), "local", localDb))
    }

    @Test
    fun `the seed runs only against a database on this machine`() {
        listOf(localDb, "jdbc:postgresql://127.0.0.1/user", "jdbc:postgresql://[::1]:5432/user").forEach {
            assertEquals(AdminPlan.LocalSeed, AdminPlan.of(props(seed = true), "local", it), it)
        }
        listOf("jdbc:postgresql://db.example.com:5432/user", "jdbc:postgresql://10.0.0.5/user", null, "").forEach {
            assertEquals(AdminPlan.SeedSkipped, AdminPlan.of(props(seed = true), "local", it), it.toString())
        }
    }

    @Test
    fun `the password is hidden from toString`() {
        val p = props("root@example.com", "long-enough-passphrase")
        assertFalse("long-enough-passphrase" in p.toString())
        assertFalse("long-enough-passphrase" in AdminPlan.of(p, "fly", null).toString())
    }
}
