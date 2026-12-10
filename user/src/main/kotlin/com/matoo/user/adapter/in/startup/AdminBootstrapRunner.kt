package com.matoo.user.adapter.`in`.startup

import com.matoo.user.application.port.`in`.AdminBootstrapUseCase
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Component
import java.security.SecureRandom
import java.util.Base64

/** Applies [AdminPlan] once at startup; nothing happens once an admin exists, and an existing member is never changed. */
@Component
@EnableConfigurationProperties(AdminProperties::class)
class AdminBootstrapRunner(
    private val props: AdminProperties,
    private val admins: AdminBootstrapUseCase,
    @Value("\${spring.profiles.active:}") private val profile: String,
    @Value("\${spring.datasource.url:}") private val datasourceUrl: String,
) : ApplicationRunner {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments) = runBlocking { apply(AdminPlan.of(props, profile, datasourceUrl)) }

    suspend fun apply(plan: AdminPlan) {
        when (plan) {
            AdminPlan.Nothing -> {
                Unit
            }

            AdminPlan.SeedSkipped -> {
                log.warn("local profile: admin seed skipped, the database is not on this machine (scripts/db/grant-admin.sh)")
            }

            is AdminPlan.Bootstrap -> {
                bootstrap(plan)
            }

            AdminPlan.LocalSeed -> {
                seed()
            }
        }
    }

    private suspend fun bootstrap(plan: AdminPlan.Bootstrap) {
        when {
            admins.hasAdmin() -> {
                log.warn(
                    "admin bootstrap: an admin already exists; remove APP__ADMIN__BOOTSTRAP_EMAIL and APP__ADMIN__BOOTSTRAP_PASSWORD",
                )
            }

            admins.createAdmin(plan.email, plan.password) -> {
                log.warn(
                    "admin bootstrap: created the admin; now remove APP__ADMIN__BOOTSTRAP_EMAIL and APP__ADMIN__BOOTSTRAP_PASSWORD",
                )
            }

            else -> {
                log.warn("admin bootstrap: that email is already a member, left unchanged (scripts/db/grant-admin.sh)")
            }
        }
    }

    private suspend fun seed() {
        if (admins.hasAdmin()) return
        val password = randomPassword()
        if (admins.createAdmin(LOCAL_SEED_EMAIL, password)) {
            log.warn("local profile: created a seed admin {}; its password is on stderr once", LOCAL_SEED_EMAIL)
            // Compromise for local development: printed once, to stderr only, never to a log sink.
            System.err.println("seed admin $LOCAL_SEED_EMAIL password: $password")
        } else {
            log.warn("local profile: admin seed skipped, {} already exists (scripts/db/grant-admin.sh)", LOCAL_SEED_EMAIL)
        }
    }

    companion object {
        /** example.com is reserved (RFC 2606). */
        const val LOCAL_SEED_EMAIL = "admin@example.com"
        private const val PASSWORD_BYTES = 24
        private val random = SecureRandom()

        /** 24 random bytes as 32 base64url characters. */
        fun randomPassword(): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(PASSWORD_BYTES).also(random::nextBytes))
    }
}
