package com.matoo.user.infrastructure.config.admin

import com.matoo.user.adapter.`in`.startup.AdminPlan
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.ConfigurableEnvironment

/** Builds [AdminPlan] while the context starts, so bad admin settings stop the start before it serves. */
@Configuration
class AdminConfig {
    @Bean
    fun adminPlan(env: ConfigurableEnvironment): AdminPlan =
        AdminPlan.of(
            bootstrapEmail = raw(env, BOOTSTRAP_EMAIL),
            bootstrapPassword = raw(env, BOOTSTRAP_PASSWORD),
            localSeed = env.getProperty("admin.local-seed", Boolean::class.java, false),
            profiles = env.activeProfiles.toList(),
            datasourceUrl = env.getProperty("spring.datasource.url"),
        )

    companion object {
        const val BOOTSTRAP_EMAIL = "APP__ADMIN__BOOTSTRAP_EMAIL"
        const val BOOTSTRAP_PASSWORD = "APP__ADMIN__BOOTSTRAP_PASSWORD"

        /** The value as written: read from the property sources directly, so `${...}` is not resolved. */
        fun raw(
            env: ConfigurableEnvironment,
            name: String,
        ): String = env.propertySources.firstNotNullOfOrNull { it.getProperty(name) }?.toString() ?: ""
    }
}
