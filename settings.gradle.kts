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
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

include(":core")
include(":auth")
// auth is part of the user service (it issues the tokens user serves); it is
// a separate module only to keep its dependencies apart.
project(":auth").projectDir = file("user/auth")
// The events each service publishes: the only part of it other services use.
include(":user-contracts")
project(":user-contracts").projectDir = file("user/contracts")
include(":board-contracts")
project(":board-contracts").projectDir = file("board/contracts")
include(":user")
include(":board")

rootProject.name = "matoo-api"
