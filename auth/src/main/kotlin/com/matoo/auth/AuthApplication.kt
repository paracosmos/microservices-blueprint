package com.matoo.auth

import com.matoo.core.util.CoreUtil
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class AuthApplication

// runApplication(*args) is the canonical Spring Boot Kotlin entry point; the spread is required.
@Suppress("SpreadOperator")
fun main(args: Array<String>) {
    CoreUtil.initEnv()
    runApplication<AuthApplication>(*args)
}
