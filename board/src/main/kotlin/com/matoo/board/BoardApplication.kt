package com.matoo.board

import com.matoo.board.adapter.`in`.cli.Command
import org.springframework.boot.WebApplicationType
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.runApplication

@SpringBootApplication
class BoardApplication

// runApplication(*args) is the canonical Spring Boot Kotlin entry point; the spread is required.
// With a command (adapter/in/cli) the context starts without a web server, runs it and exits.
@Suppress("SpreadOperator")
fun main(args: Array<String>) {
    if (Command.select(args) == null) {
        runApplication<BoardApplication>(*args)
    } else {
        SpringApplicationBuilder(BoardApplication::class.java)
            .web(WebApplicationType.NONE)
            .run(*args.drop(1).toTypedArray())
    }
}
