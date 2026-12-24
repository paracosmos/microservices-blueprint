plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
    alias(libs.plugins.graalvm.native)

    alias(libs.plugins.kotlin.allopen)
    alias(libs.plugins.kotlin.noarg)
    alias(libs.plugins.kotlin.jpa)
}

description = "user"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":user-contracts"))
    implementation(project(":board-contracts"))
    implementation(project(":auth"))
    implementation(libs.bundles.kotlinxEcosystem)
    implementation(libs.bundles.springFramework)

    implementation("org.springframework.boot:spring-boot-starter-data-redis-reactive")
    implementation("org.springframework.boot:spring-boot-starter-rabbitmq")

    // openapi (swagger)
    implementation("org.springdoc:springdoc-openapi-starter-webflux-ui:${property("springdoc")}")

    // repository
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.postgresql:postgresql")
    implementation("com.mysql:mysql-connector-j")

    // flyway
    // Boot 4 keeps Flyway auto-configuration in its own module; flyway-core alone
    // never runs the migrations.
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("org.flywaydb:flyway-mysql")

    // webpush
    // web-push 5.1.2 is the last release and pins old, vulnerable libraries. Only its
    // PushAsyncService uses async-http-client (WebPushClientAdapter uses PushService),
    // so it is left out; jose4j, which signs the VAPID token, is raised to a fixed release.
    implementation("nl.martijndwars:web-push:${property("webPush")}") {
        exclude(group = "org.asynchttpclient", module = "async-http-client")
    }
    constraints {
        implementation("org.bitbucket.b_c:jose4j:${property("jose4j")}") {
            because("web-push brings jose4j 0.7.9 (GHSA-jgvc-jfgh-rjvv, GHSA-6qvw-249j-h44c, GHSA-3677-xxcr-wjqv)")
        }
    }
    implementation("org.bouncycastle:bcprov-jdk18on:${property("bouncycastle")}")
    // WebPushClientAdapter reads web-push's Apache HttpResponse; web-push puts
    // httpcore only on the runtime classpath (Eureka's client used to bring it in).
    implementation("org.apache.httpcomponents:httpcore:${property("httpcore")}")
    // WebPushClientAdapter sends web-push's prepared request through its own client without redirects;
    // web-push puts httpasyncclient only on the runtime classpath.
    implementation("org.apache.httpcomponents:httpasyncclient:${property("httpasyncclient")}")

    // BCryptPasswordEncoder (Spring Cloud Commons used to bring it in).
    implementation("org.springframework.security:spring-security-crypto")

    // mail
    implementation("org.springframework.boot:spring-boot-starter-mail")
    implementation("software.amazon.awssdk:sesv2")
    implementation("org.springframework.boot:spring-boot-starter-thymeleaf")

    // object storage (core), for profile photos
    implementation("software.amazon.awssdk:s3")
    implementation("software.amazon.awssdk:apache-client")

    // resilience4j
    implementation("io.github.resilience4j:resilience4j-circuitbreaker")
    implementation("io.github.resilience4j:resilience4j-retry")
    // Not in resilience4j-bom 2.4.0 (the Spring Cloud BOM used to pin it).
    implementation("io.github.resilience4j:resilience4j-spring-boot4:${libs.versions.resilience4j.get()}")

    // observability: Prometheus scrape endpoint (registry autoconfigured at runtime)
    runtimeOnly(libs.micrometer.registry.prometheus)
    runtimeOnly("com.h2database:h2")

    // ArchUnit hexagonal rules (shared factory in core testFixtures)
    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.archunit.junit5)
    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")

    testImplementation(libs.bundles.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

dependencyManagement {
    imports {
        mavenBom("org.springframework.boot:spring-boot-dependencies:${libs.versions.springBootVersion.get()}")
        mavenBom("io.github.resilience4j:resilience4j-bom:${libs.versions.resilience4j.get()}")
        mavenBom("software.amazon.awssdk:bom:${property("awssdk")}")
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
    }
}

allOpen {
    annotation("jakarta.persistence.Entity")
    annotation("jakarta.persistence.MappedSuperclass")
    annotation("jakarta.persistence.Embeddable")
}

noArg {
    annotation("jakarta.persistence.Entity")
}

tasks.bootJar {
    enabled = true
}

// Native image through Cloud Native Buildpacks (./gradlew :<service>:bootBuildImage).
// Spring Boot 4 needs a GraalVM/NIK for Java 25 to build native images; the
// application itself still targets Java 21.
tasks.bootBuildImage {
    environment.put("BP_JVM_VERSION", "25")
}

// COMPROMISE: relies on an experimental GraalVM option that may change between releases;
// without it Netty on Java 25 cannot free direct buffers (Arena.ofShared) in a native image.
graalvmNative {
    binaries.named("main") {
        buildArgs.addAll("-H:+UnlockExperimentalVMOptions", "-H:+SharedArenaSupport")
    }
}

// user and board unpack the same GraalVM reachability metadata repository into
// the Gradle home; in a parallel build one would read it half unpacked.
tasks.named("collectReachabilityMetadata") {
    mustRunAfter(":board:collectReachabilityMetadata")
}
