plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
    alias(libs.plugins.graalvm.native)

    alias(libs.plugins.kotlin.allopen)
    alias(libs.plugins.kotlin.noarg)
    alias(libs.plugins.kotlin.jpa)
    alias(libs.plugins.kotlin.kapt)
}

description = "board"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":user-contracts"))
    implementation(project(":board-contracts"))
    implementation(libs.bundles.kotlinxEcosystem)
    implementation(libs.bundles.springFramework)

    implementation("org.springframework.boot:spring-boot-starter-data-redis-reactive")
    implementation("org.springframework.boot:spring-boot-starter-rabbitmq")

    // openapi / swagger (WebFlux)
    implementation("org.springdoc:springdoc-openapi-starter-webflux-ui:${property("springdoc")}")

    // repository
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.postgresql:postgresql")
//    implementation("com.mysql:mysql-connector-j")

    // querydsl (version managed by Spring Boot BOM)
    implementation("com.querydsl:querydsl-jpa::jakarta")
    kapt("com.querydsl:querydsl-apt::jakarta")
    kapt("jakarta.annotation:jakarta.annotation-api")
    kapt("jakarta.persistence:jakarta.persistence-api")

    // flyway
    // Boot 4 keeps Flyway auto-configuration in its own module; flyway-core alone
    // never runs the migrations.
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
//    implementation("org.flywaydb:flyway-mysql")

    // aws
    implementation("software.amazon.awssdk:s3")
    implementation("software.amazon.awssdk:apache-client")

    // resilience4j: circuit breaker on the search engine calls, state exported through Micrometer
    implementation("io.github.resilience4j:resilience4j-circuitbreaker")
    implementation("io.github.resilience4j:resilience4j-micrometer")

    // observability: Prometheus scrape endpoint (registry autoconfigured at runtime)
    runtimeOnly(libs.micrometer.registry.prometheus)
    runtimeOnly("com.h2database:h2")

    // ArchUnit hexagonal rules (shared factory in core testFixtures)
    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.archunit.junit5)
    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")

    testImplementation(libs.bundles.test)
    testImplementation(libs.micrometer.registry.prometheus)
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
