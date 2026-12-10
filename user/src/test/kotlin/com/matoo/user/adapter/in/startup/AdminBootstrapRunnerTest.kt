package com.matoo.user.adapter.`in`.startup

import com.matoo.user.application.port.`in`.AdminBootstrapUseCase
import com.matoo.user.application.port.`in`.AdminCreation
import com.matoo.user.domain.model.user.AdminAccount
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AdminBootstrapRunnerTest {
    /** Records each call and answers with [answer]. */
    private class Admins(
        val answer: AdminCreation = AdminCreation.CREATED,
    ) : AdminBootstrapUseCase {
        val calls = mutableListOf<String>()

        override suspend fun bootstrapAdmin(
            email: String,
            password: String,
        ) = answer.also { calls.add("bootstrap $email") }

        override suspend fun seedAdmin(
            email: String,
            password: String,
        ) = answer.also {
            assertTrue(AdminAccount.isPassword(password))
            calls.add("seed $email")
        }
    }

    private suspend fun run(
        plan: AdminPlan,
        admins: Admins = Admins(),
    ) = admins.also { AdminBootstrapRunner(plan, it).execute(plan) }.calls

    @Test
    fun `each plan calls its use case`() =
        runBlocking {
            assertEquals(listOf("seed ${AdminBootstrapRunner.LOCAL_SEED_EMAIL}"), run(AdminPlan.LocalSeed))
            assertEquals(listOf("bootstrap root@example.com"), run(AdminPlan.Bootstrap("root@example.com", "long-enough-passphrase")))
            assertEquals(emptyList(), run(AdminPlan.None))
            assertEquals(emptyList(), run(AdminPlan.SeedSkipped))
        }

    @Test
    fun `every outcome is handled`() =
        runBlocking {
            AdminCreation.entries.forEach {
                run(AdminPlan.Bootstrap("root@example.com", "long-enough-passphrase"), Admins(it))
                run(AdminPlan.LocalSeed, Admins(it))
            }
        }

    @Test
    fun `random passwords meet the policy and differ`() {
        val a = AdminBootstrapRunner.randomPassword()
        assertTrue(AdminAccount.isPassword(a))
        assertTrue(a != AdminBootstrapRunner.randomPassword())
    }
}
