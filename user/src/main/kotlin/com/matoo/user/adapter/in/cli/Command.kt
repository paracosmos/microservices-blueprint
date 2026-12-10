package com.matoo.user.adapter.`in`.cli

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
    private const val PROPERTY = "app.command"

    /** The command this process runs, or null when it serves. */
    fun current(): String? = System.getProperty(PROPERTY)

    /** Picks the command from the first argument; an unknown word is an error, options pass through. */
    fun select(args: Array<String>): String? {
        val first = args.firstOrNull()?.takeUnless { it.startsWith("-") } ?: return null
        require(first == PURGE_WITHDRAWN) { "unknown command: $first (known: $PURGE_WITHDRAWN)" }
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
