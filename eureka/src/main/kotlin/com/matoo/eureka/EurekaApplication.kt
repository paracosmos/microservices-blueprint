package com.matoo.eureka

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.netflix.eureka.server.EnableEurekaServer

@SpringBootApplication
@EnableEurekaServer
class EurekaApplication

// runApplication(*args) is the canonical Spring Boot Kotlin entry point; the spread is required.
@Suppress("SpreadOperator")
fun main(args: Array<String>) {
    runApplication<EurekaApplication>(*args)
}
