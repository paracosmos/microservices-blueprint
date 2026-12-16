package com.matoo.user.adapter.`in`.startup

import com.matoo.user.adapter.`in`.cli.Command
import com.matoo.user.application.port.`in`.AdminBootstrapUseCase
import com.matoo.user.application.port.`in`.AdminCreation
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.stereotype.Component
import java.security.SecureRandom
import java.util.Base64

/** Carries out [AdminPlan] once at startup; an existing admin or member is never changed. */
@Component
class AdminBootstrapRunner(
    private val plan: AdminPlan,
    private val admins: AdminBootstrapUseCase,
) : ApplicationRunner {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments) {
        if (Command.current() == null) runBlocking { execute(plan) }
    }

    suspend fun execute(plan: AdminPlan) {
        when (plan) {
            AdminPlan.None -> {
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
        when (admins.bootstrapAdmin(plan.email, plan.password)) {
            AdminCreation.CREATED -> log.warn("admin bootstrap: created the admin; now remove $SETTINGS")
            AdminCreation.ADMIN_EXISTS -> log.warn("admin bootstrap: an admin already exists; remove $SETTINGS")
            else -> log.warn("admin bootstrap: that email is already a member, left unchanged (scripts/db/grant-admin.sh)")
        }
    }

    private suspend fun seed() {
        val password = randomPassword()
        if (admins.seedAdmin(LOCAL_SEED_EMAIL, password) == AdminCreation.CREATED) {
            log.warn("local profile: created a seed admin {}; its password is on stderr once", LOCAL_SEED_EMAIL)
            // Compromise for local development: printed once to stderr, kept out of the log pipeline.
            System.err.println("seed admin $LOCAL_SEED_EMAIL password: $password")
        }
    }

    companion object {
        /** example.com is reserved (RFC 2606). */
        const val LOCAL_SEED_EMAIL = "admin@example.com"
        private const val SETTINGS = "APP__ADMIN__BOOTSTRAP_EMAIL and APP__ADMIN__BOOTSTRAP_PASSWORD"
        private const val PASSWORD_BYTES = 24
        private val random = SecureRandom()

        fun randomPassword(): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(PASSWORD_BYTES).also(random::nextBytes))
    }
}
