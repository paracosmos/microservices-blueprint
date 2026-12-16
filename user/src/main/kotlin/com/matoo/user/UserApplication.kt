package com.matoo.user

import com.matoo.user.adapter.`in`.cli.Command
import com.matoo.user.infrastructure.config.UserModuleConfig
import org.springframework.boot.WebApplicationType
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Import

// Scans the auth module too: sign-in and token issuance run in this service.
@SpringBootApplication(scanBasePackages = ["com.matoo.user", "com.matoo.auth"])
@Import(UserModuleConfig::class)
class UserApplication

// runApplication(*args) is the canonical Spring Boot Kotlin entry point; the spread is required.
// With a command (adapter/in/cli) the context starts without a web server, runs it and exits.
@Suppress("SpreadOperator")
fun main(args: Array<String>) {
    if (Command.select(args) == null) {
        runApplication<UserApplication>(*args)
    } else {
        SpringApplicationBuilder(UserApplication::class.java)
            .web(WebApplicationType.NONE)
            .run(*args.drop(1).toTypedArray())
    }
}
