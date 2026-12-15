package com.matoo.user.adapter.`in`.cli

import com.matoo.user.adapter.`in`.auth.TotpKeyRotation
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.application.port.`in`.WithdrawalUseCase
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.SpringApplication
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import kotlin.system.exitProcess

/** One-shot commands of the user binary; with one, the process runs it and exits instead of serving. */
object Command {
    const val PURGE_WITHDRAWN = "purge-withdrawn"
    const val REPUBLISH_MEMBERS = "republish-members"
    const val REENCRYPT_TOTP = "reencrypt-totp"
    private val KNOWN = listOf(PURGE_WITHDRAWN, REPUBLISH_MEMBERS, REENCRYPT_TOTP)
    private const val PROPERTY = "app.command"

    /** The command this process runs, or null when it serves. */
    fun current(): String? = System.getProperty(PROPERTY)

    /** Picks the command from the first argument; an unknown word is an error, options pass through. */
    fun select(args: Array<String>): String? {
        val first = args.firstOrNull()?.takeUnless { it.startsWith("-") } ?: return null
        require(first in KNOWN) { "unknown command: $first (known: ${KNOWN.joinToString()})" }
        System.setProperty(PROPERTY, first)
        return first
    }
}

/** Runs the purge before any other runner, then ends the process with its exit code. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class PurgeWithdrawnCommand(
    private val withdrawalUseCase: WithdrawalUseCase,
    private val context: ConfigurableApplicationContext,
) : ApplicationRunner {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments) {
        if (Command.current() != Command.PURGE_WITHDRAWN) return
        val purged = runBlocking { withdrawalUseCase.purgeWithdrawn() }
        log.info("purged withdrawn members: count={}", purged)
        exitProcess(SpringApplication.exit(context))
    }
}

/**
 * Records every member's snapshot again, for a board copy that is new or lost; the outbox relay
 * sends them before the process exits (a broker that is down leaves them to the serving process).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class RepublishMembersCommand(
    private val userUseCase: UserUseCase,
    private val context: ConfigurableApplicationContext,
) : ApplicationRunner {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments) {
        if (Command.current() != Command.REPUBLISH_MEMBERS) return
        val batches = runBlocking { userUseCase.republishMembers() }
        log.info("republished members: batches={}", batches)
        exitProcess(SpringApplication.exit(context))
    }
}

/**
 * Seals every TOTP secret an older key sealed again with the current key, then exits; a non-zero exit when a
 * secret's key is not configured (docs/runbook.md 3-1b).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class ReencryptTotpCommand(
    private val rotation: TotpKeyRotation,
    private val context: ConfigurableApplicationContext,
) : ApplicationRunner {
    override fun run(args: ApplicationArguments) {
        if (Command.current() != Command.REENCRYPT_TOTP) return
        val result = runBlocking { rotation.reencrypt() }
        exitProcess(SpringApplication.exit(context, { if (result.failed == 0) 0 else 1 }))
    }
}
