pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    // Use Maven Central as the default repository (where Gradle will download dependencies) in all subprojects.
    @Suppress("UnstableApiUsage")
    repositories {
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.8.0"
}

include(":core")
// Internal gRPC contract (board -> user); the same .proto as the Rust services.
include(":proto")
include(":auth")
// auth is part of the user service (it issues the tokens user serves); it is
// a separate module only to keep its dependencies apart.
project(":auth").projectDir = file("user/auth")
include(":user")
include(":board")

rootProject.name = "matoo-api"
