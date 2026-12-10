package com.matoo.user.adapter.`in`.startup

import com.matoo.user.application.port.`in`.AdminBootstrapUseCase
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AdminBootstrapRunnerTest {
    /** Members by email; the admins among them. */
    private class Admins : AdminBootstrapUseCase {
        val members = mutableMapOf<String, Boolean>()

        override suspend fun createAdmin(
            email: String,
            password: String,
        ): Boolean = members.putIfAbsent(email, true) == null

        override suspend fun hasAdmin() = members.containsValue(true)
    }

    private fun runner(admins: Admins) = AdminBootstrapRunner(AdminProperties(), admins, "local", "")

    @Test
    fun `the seed creates one admin and then does nothing`() =
        runBlocking {
            val admins = Admins()
            runner(admins).apply(AdminPlan.LocalSeed)
            runner(admins).apply(AdminPlan.LocalSeed)
            assertEquals(mapOf(AdminBootstrapRunner.LOCAL_SEED_EMAIL to true), admins.members)
        }

    @Test
    fun `the bootstrap does nothing once an admin exists`() =
        runBlocking {
            val admins = Admins()
            runner(admins).apply(AdminPlan.Bootstrap("first@example.com", "long-enough-passphrase"))
            runner(admins).apply(AdminPlan.Bootstrap("second@example.com", "long-enough-passphrase"))
            assertEquals(setOf("first@example.com"), admins.members.keys)
        }

    @Test
    fun `the bootstrap leaves an existing member alone`() =
        runBlocking {
            val admins = Admins().apply { members["kim@example.com"] = false }
            runner(admins).apply(AdminPlan.Bootstrap("kim@example.com", "long-enough-passphrase"))
            assertEquals(mapOf("kim@example.com" to false), admins.members)
        }

    @Test
    fun `random passwords meet the policy and differ`() {
        val a = AdminBootstrapRunner.randomPassword()
        assertEquals(32, a.length)
        assertTrue(a != AdminBootstrapRunner.randomPassword())
    }
}
