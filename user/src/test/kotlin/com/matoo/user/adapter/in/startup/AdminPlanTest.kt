package com.matoo.user.adapter.`in`.startup

import org.junit.jupiter.api.assertThrows
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

class AdminPlanTest {
    private val localDb = "jdbc:postgresql://localhost:5432/user"
    private val local = listOf("local")

    private fun plan(
        email: String = "",
        password: String = "",
        seed: Boolean = false,
        profiles: List<String> = listOf("fly"),
        url: String? = null,
    ) = AdminPlan.of(email, password, seed, profiles, url)

    @Test
    fun `nothing unless configured`() {
        listOf("local", "k8s", "fly").forEach { assertEquals(AdminPlan.None, plan(profiles = listOf(it), url = localDb)) }
    }

    @Test
    fun `bootstrap needs both values`() {
        assertThrows<IllegalArgumentException> { plan(email = "root@example.com") }
        assertThrows<IllegalArgumentException> { plan(password = "long-enough-passphrase") }
    }

    @Test
    fun `bootstrap checks the email and the password policy`() {
        assertThrows<IllegalArgumentException> { plan("root@example.com", "short") }
        assertThrows<IllegalArgumentException> { plan("root@example.com", "a".repeat(129)) }
        assertThrows<IllegalArgumentException> { plan("not-an-email", "long-enough-passphrase") }
        val bootstrap = plan(" Root@Example.com ", "a".repeat(15))
        assertIs<AdminPlan.Bootstrap>(bootstrap)
        assertEquals("root@example.com", bootstrap.email)
    }

    @Test
    fun `the seed needs local as the only profile`() {
        assertEquals(AdminPlan.LocalSeed, plan(seed = true, profiles = local, url = localDb))
        listOf(listOf("k8s"), listOf("fly"), listOf("local", "debug"), emptyList()).forEach {
            assertThrows<IllegalArgumentException>(it.toString()) { plan(seed = true, profiles = it, url = localDb) }
        }
    }

    @Test
    fun `the bootstrap pair wins over the seed`() {
        assertIs<AdminPlan.Bootstrap>(plan("root@example.com", "long-enough-passphrase", true, local, localDb))
    }

    @Test
    fun `the seed runs only against a database on this machine`() {
        listOf(localDb, "jdbc:postgresql://127.0.0.1/user", "jdbc:postgresql://[::1]:5432/user").forEach {
            assertEquals(AdminPlan.LocalSeed, plan(seed = true, profiles = local, url = it), it)
        }
        listOf(
            "jdbc:postgresql://db.example.com:5432/user",
            "jdbc:postgresql://10.0.0.5/user",
            "jdbc:postgresql://localhost@db.example.com/user",
            "jdbc:postgresql://localhost:5432,db.example.com:5432/user",
            null,
            "",
        ).forEach {
            assertEquals(AdminPlan.SeedSkipped, plan(seed = true, profiles = local, url = it), it.toString())
        }
    }

    @Test
    fun `the password is hidden from toString`() {
        assertFalse("long-enough-passphrase" in plan("root@example.com", "long-enough-passphrase").toString())
    }
}
