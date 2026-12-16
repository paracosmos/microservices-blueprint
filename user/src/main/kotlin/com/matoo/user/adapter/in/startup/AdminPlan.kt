package com.matoo.user.adapter.`in`.startup

import com.matoo.user.domain.model.user.AdminAccount
import java.net.URI

/** What to do about administrators at startup. There is no default admin account. */
sealed interface AdminPlan {
    data object None : AdminPlan

    class Bootstrap(
        val email: String,
        val password: String,
    ) : AdminPlan {
        override fun toString() = "Bootstrap(email=$email, password=***)"
    }

    data object LocalSeed : AdminPlan

    /** The seed is on but the database is not on this machine. */
    data object SeedSkipped : AdminPlan

    companion object {
        const val LOCAL_PROFILE = "local"
        private val LOOPBACK = setOf("localhost", "127.0.0.1", "::1", "[::1]")

        /** Validates the settings; a bad pair, or a seed unless `local` is the only profile, is an error. */
        fun of(
            bootstrapEmail: String,
            bootstrapPassword: String,
            localSeed: Boolean,
            profiles: List<String>,
            datasourceUrl: String?,
        ): AdminPlan {
            val email = AdminAccount.normalizeEmail(bootstrapEmail)
            require(!localSeed || profiles == listOf(LOCAL_PROFILE)) {
                "admin.local-seed is for the local profile only (profiles $profiles)"
            }
            return when {
                email.isEmpty() && bootstrapPassword.isEmpty() -> {
                    when {
                        !localSeed -> None
                        isOnThisMachine(datasourceUrl) -> LocalSeed
                        else -> SeedSkipped
                    }
                }

                email.isEmpty() || bootstrapPassword.isEmpty() -> {
                    throw IllegalArgumentException(
                        "set both APP__ADMIN__BOOTSTRAP_EMAIL and APP__ADMIN__BOOTSTRAP_PASSWORD, or neither",
                    )
                }

                else -> {
                    require(AdminAccount.isEmail(email)) { "APP__ADMIN__BOOTSTRAP_EMAIL is not an email address" }
                    require(AdminAccount.isPassword(bootstrapPassword)) {
                        "APP__ADMIN__BOOTSTRAP_PASSWORD needs ${AdminAccount.MIN_PASSWORD} to ${AdminAccount.MAX_PASSWORD} characters"
                    }
                    Bootstrap(email, bootstrapPassword)
                }
            }
        }

        /** A JDBC URL with a single loopback host. */
        fun isOnThisMachine(datasourceUrl: String?): Boolean {
            val host = datasourceUrl?.removePrefix("jdbc:")?.let { runCatching { URI(it).host }.getOrNull() }
            return host != null && host.lowercase() in LOOPBACK
        }
    }
}
