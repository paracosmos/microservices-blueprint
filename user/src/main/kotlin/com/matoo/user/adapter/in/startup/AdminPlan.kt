package com.matoo.user.adapter.`in`.startup

import java.net.URI

/** What to do about administrators at startup. There is no default admin account. */
sealed interface AdminPlan {
    data object Nothing : AdminPlan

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
        const val MIN_PASSWORD = 15
        const val MAX_PASSWORD = 128
        private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+$")
        private val LOOPBACK = setOf("localhost", "127.0.0.1", "::1", "[::1]")

        /** Validates the settings; a bad pair, or a seed outside the local profile, is an error. */
        fun of(
            props: AdminProperties,
            profile: String,
            datasourceUrl: String?,
        ): AdminPlan {
            val email = props.bootstrapEmail.trim().lowercase()
            val password = props.bootstrapPassword
            require(!props.localSeed || profile == LOCAL_PROFILE) {
                "admin.local-seed is for the local profile only (profile $profile)"
            }
            return when {
                email.isEmpty() && password.isEmpty() -> {
                    when {
                        !props.localSeed -> Nothing
                        isOnThisMachine(datasourceUrl) -> LocalSeed
                        else -> SeedSkipped
                    }
                }

                email.isEmpty() || password.isEmpty() -> {
                    throw IllegalArgumentException(
                        "set both APP__ADMIN__BOOTSTRAP_EMAIL and APP__ADMIN__BOOTSTRAP_PASSWORD, or neither",
                    )
                }

                else -> {
                    require(EMAIL.matches(email)) { "APP__ADMIN__BOOTSTRAP_EMAIL is not an email address" }
                    require(password.codePointCount(0, password.length) in MIN_PASSWORD..MAX_PASSWORD) {
                        "APP__ADMIN__BOOTSTRAP_PASSWORD needs $MIN_PASSWORD to $MAX_PASSWORD characters"
                    }
                    Bootstrap(email, password)
                }
            }
        }

        /** A JDBC URL whose host is a loopback address. */
        fun isOnThisMachine(datasourceUrl: String?): Boolean {
            val host = datasourceUrl?.removePrefix("jdbc:")?.let { runCatching { URI(it).host }.getOrNull() }
            return host != null && host.lowercase() in LOOPBACK
        }
    }
}
