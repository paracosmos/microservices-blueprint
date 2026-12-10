import com.google.protobuf.gradle.id

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.spring.dependency.management)
    alias(libs.plugins.protobuf)
}

description = "gRPC contract between board (client) and user (server)"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

// Keep Kotlin artifacts at the plugin's version, as the Spring Boot plugin does in the other modules.
extra["kotlin.version"] = libs.versions.kotlin.get()

dependencyManagement {
    imports {
        mavenBom("org.springframework.boot:spring-boot-dependencies:${libs.versions.springBootVersion.get()}")
    }
}

dependencies {
    api("io.grpc:grpc-protobuf")
    api("io.grpc:grpc-stub")
    api("io.grpc:grpc-kotlin-stub")
    api("com.google.protobuf:protobuf-java")
    api(libs.kotlinx.coroutines)
}

// Versions of the code generators follow the libraries the Spring Boot BOM picks.
val bom = dependencyManagement.importedProperties

fun bomVersion(key: String): String = checkNotNull(bom[key]) { "Spring Boot BOM has no $key" }

protobuf {
    protoc { artifact = "com.google.protobuf:protoc:${bomVersion("protobuf-java.version")}" }
    plugins {
        id("grpc") { artifact = "io.grpc:protoc-gen-grpc-java:${bomVersion("grpc-java.version")}" }
        id("grpckt") { artifact = "io.grpc:protoc-gen-grpc-kotlin:${bomVersion("grpc-kotlin.version")}:jdk8@jar" }
    }
    generateProtoTasks {
        all().forEach {
            it.plugins {
                id("grpc")
                id("grpckt")
            }
        }
    }
}

// Generated code is not linted.
extensions.configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
    filter { exclude { it.file.invariantSeparatorsPath.contains("/build/generated/") } }
}

// Generated stubs are not analysed.
sonar { isSkipProject = true }
