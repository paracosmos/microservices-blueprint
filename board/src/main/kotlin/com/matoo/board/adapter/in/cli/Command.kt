package com.matoo.board.adapter.`in`.cli

import com.matoo.board.application.port.`in`.PostSearchUseCase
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

/** One-shot commands of the board binary; with one, the process runs it and exits instead of serving. */
object Command {
    const val REINDEX_SEARCH = "reindex-search"
    private val KNOWN = listOf(REINDEX_SEARCH)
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

/**
 * Builds a new search index from the database and switches searches to it, for a first start, a
 * mapping change or an index lost on the host; searches keep the old index until the switch.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class ReindexSearchCommand(
    private val searchUseCase: PostSearchUseCase,
    private val context: ConfigurableApplicationContext,
) : ApplicationRunner {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments) {
        if (Command.current() != Command.REINDEX_SEARCH) return
        val code =
            runCatching { runBlocking { searchUseCase.rebuild() } }
                .onSuccess { log.info("search index rebuilt: posts={}", it) }
                .onFailure { log.error("search index rebuild failed: {}", it.message) }
                .fold({ 0 }, { 1 })
        exitProcess(SpringApplication.exit(context, { code }))
    }
}
