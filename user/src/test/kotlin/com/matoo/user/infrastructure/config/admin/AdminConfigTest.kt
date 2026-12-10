package com.matoo.user.infrastructure.config.admin

import com.matoo.user.adapter.`in`.startup.AdminPlan
import org.springframework.boot.bootstrap.DefaultBootstrapContext
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.io.DefaultResourceLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class AdminConfigTest {
    private fun environment(
        profile: String,
        env: Map<String, Any> = emptyMap(),
    ) = StandardEnvironment().apply {
        propertySources.addFirst(MapPropertySource("test", env))
        setActiveProfiles(profile)
        ConfigDataEnvironmentPostProcessor.applyTo(this, DefaultResourceLoader(), DefaultBootstrapContext(), emptyList())
    }

    private val localDb = mapOf("spring.datasource.url" to "jdbc:postgresql://localhost:5432/user")

    @Test
    fun `only the local profile seeds an admin`() {
        assertEquals(AdminPlan.LocalSeed, AdminConfig().adminPlan(environment("local", localDb)))
        assertEquals(AdminPlan.None, AdminConfig().adminPlan(environment("fly", localDb)))
        assertEquals(AdminPlan.None, AdminConfig().adminPlan(environment("local", localDb + ("APP__ADMIN__LOCAL_SEED" to "false"))))
    }

    @Test
    fun `the bootstrap pair is read as written`() {
        listOf("abc\${HOME}defghijklmnop", "123456789012345678901234").forEach { password ->
            val env = mapOf(AdminConfig.BOOTSTRAP_EMAIL to "root@example.com", AdminConfig.BOOTSTRAP_PASSWORD to password)
            val plan = AdminConfig().adminPlan(environment("fly", env))
            assertIs<AdminPlan.Bootstrap>(plan)
            assertEquals(password, plan.password)
        }
    }
}
