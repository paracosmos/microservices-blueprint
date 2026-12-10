plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

// Sign-in and token issuance, packaged as a library that the user service
// runs in-process (see AuthModuleConfig). To split it back into its own
// service, give it a Spring Boot entry point and an HTTP UserClientPort adapter.
description = "auth"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.bundles.kotlinxEcosystem)
    implementation(libs.bundles.springFramework)
    implementation("org.springframework.boot:spring-boot-starter-data-redis-reactive")

    implementation("org.springdoc:springdoc-openapi-starter-webflux-ui:${property("springdoc")}")

    // observability: Prometheus scrape endpoint (registry autoconfigured at runtime)
    // ArchUnit hexagonal rules (shared factory in core testFixtures)
    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.archunit.junit5)

    testImplementation(libs.bundles.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

dependencyManagement {
    imports {
        mavenBom("org.springframework.boot:spring-boot-dependencies:${libs.versions.springBootVersion.get()}")
        mavenBom("io.github.resilience4j:resilience4j-bom:${libs.versions.resilience4j.get()}")
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict")
    }
}

tasks.jar {
    enabled = true
}

tasks.bootJar {
    enabled = false
}
