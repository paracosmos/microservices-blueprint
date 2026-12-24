plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
    // No-arg constructors for the outbox entity (event/outbox/jpa).
    alias(libs.plugins.kotlin.jpa)
    alias(libs.plugins.kotlin.allopen)

    // Publishes the shared ArchUnit hexagonal rules as a test-fixtures artifact
    // consumed by the other modules via testFixtures(project(":core")).
    `java-test-fixtures`
}

description = "core"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

dependencies {
    implementation(libs.bundles.kotlinxEcosystem)
    implementation(libs.bundles.springFramework)

    api("org.springframework.boot:spring-boot-starter-webclient")

    // spring-tx: PlatformTransactionManager / TransactionTemplate for TxExecutor.
    // Not in the springFramework bundle; api-exposed so services inherit it.
    api("org.springframework:spring-tx")

    // jackson
    api("tools.jackson.module:jackson-module-kotlin")
    api("tools.jackson.core:jackson-databind")

    // jwt
    api("io.jsonwebtoken:jjwt-api:${property("jjwt")}")
    runtimeOnly("io.jsonwebtoken:jjwt-impl:${property("jjwt")}")
    runtimeOnly("io.jsonwebtoken:jjwt-jackson:${property("jjwt")}")
    // micrometer-tracing
    api("io.micrometer:micrometer-observation")
    api("io.micrometer:micrometer-tracing")
    // OpenTelemetry bridge (W3C traceparent). Neutral tracer/propagator types keep
    // TraceWebClientFilter/WebClientTracingConfig unchanged across the brave->otel swap.
    api("io.micrometer:micrometer-tracing-bridge-otel")
    // OpenTelemetry SDK and OTLP export of traces and logs (Spring Boot 4 auto-configuration).
    api("org.springframework.boot:spring-boot-starter-opentelemetry")
    runtimeOnly(libs.opentelemetry.exporter.otlp)
    // Log records to OTLP and errors to Sentry, attached at startup only when configured
    // (TelemetryAppenders).
    api("io.opentelemetry.instrumentation:opentelemetry-logback-appender-1.0:${property("otelLogback")}")
    api("io.sentry:sentry-logback:${property("sentry")}")
    api("io.micrometer:context-propagation")
    // logback
    api("net.logstash.logback:logstash-logback-encoder:${property("logbackEncoder")}")

    // Shared hexagonal ArchUnit rules live in src/testFixtures. spring-tx (api) is visible
    // here so the rules can reference @Transactional for the adapter-transaction check.
    testFixturesImplementation(libs.archunit.junit5)
    // PostgresTest: a Spring test on a real PostgreSQL.
    testFixturesImplementation(libs.bundles.test)

    compileOnly("com.querydsl:querydsl-core")
    // @Schema of the shared response types; springdoc brings it at run time.
    compileOnly(libs.swagger.annotations)
    // Event publishers and consumers shared by the services, which bring these.
    compileOnly("org.springframework.boot:spring-boot-starter-rabbitmq")
    compileOnly("org.springframework.boot:spring-boot-starter-data-redis-reactive")
    compileOnly("org.springframework.boot:spring-boot-starter-data-jpa")
    // Object storage on S3, for a service that keeps files.
    compileOnly("software.amazon.awssdk:s3")

    testImplementation(libs.bundles.test)
    testImplementation("org.springframework.boot:spring-boot-starter-rabbitmq")
    testImplementation("org.springframework.boot:spring-boot-starter-data-redis-reactive")
    testImplementation("org.springframework:spring-jdbc")
    testImplementation("software.amazon.awssdk:s3")
    testRuntimeOnly(libs.junit.platform.launcher)
}

dependencyManagement {
    imports {
        mavenBom("org.springframework.boot:spring-boot-dependencies:${libs.versions.springBootVersion.get()}")
        mavenBom("software.amazon.awssdk:bom:${property("awssdk")}")
    }
}

kotlin {
    jvmToolchain(21)
}

// core is a shared library consumed via `project(":core")`, so the plain `jar`
// must stay enabled to expose its artifact to dependent modules. Only the
// executable bootJar is disabled (core is not runnable on its own).
tasks.jar {
    enabled = true
}

tasks.bootJar {
    enabled = false
}

allOpen {
    annotation("jakarta.persistence.Entity")
}
