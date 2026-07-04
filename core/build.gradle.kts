plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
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

    api("org.springframework.cloud:spring-cloud-starter-loadbalancer")

    // spring-tx: PlatformTransactionManager / TransactionTemplate for TxExecutor.
    // Not in the springFramework bundle; api-exposed so user/board inherit it.
    api("org.springframework:spring-tx")

    // jackson
    api("com.fasterxml.jackson.module:jackson-module-kotlin")
    api("com.fasterxml.jackson.core:jackson-databind")

    // env
    api("io.github.cdimascio:dotenv-kotlin:${property("dotenv")}")
    // ulid
    implementation("com.github.f4b6a3:ulid-creator:${property("ulid")}")
    // jwt
    api("io.jsonwebtoken:jjwt-api:${property("jjwt")}")
    runtimeOnly("io.jsonwebtoken:jjwt-impl:${property("jjwt")}")
    runtimeOnly("io.jsonwebtoken:jjwt-jackson:${property("jjwt")}")
    // micrometer-tracing
    api("io.micrometer:micrometer-observation")
    api("io.micrometer:micrometer-tracing")
    api("io.micrometer:micrometer-tracing-bridge-brave")
    api("io.micrometer:context-propagation")
    // logback
    api("net.logstash.logback:logstash-logback-encoder:${property("logbackEncoder")}")

    testImplementation(libs.bundles.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

dependencyManagement {
    imports {
        mavenBom("org.springframework.boot:spring-boot-dependencies:${libs.versions.springBootVersion.get()}")
        mavenBom("org.springframework.cloud:spring-cloud-dependencies:${libs.versions.springCloudVersion.get()}")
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
