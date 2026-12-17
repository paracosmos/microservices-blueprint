plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.sonarqube)
}

sonar {
    properties {
        property("sonar.projectKey", "matoo-api")
        property("sonar.projectName", "matoo-api")
    }
}

subprojects {
    apply(plugin = "org.jetbrains.kotlin.jvm")
    apply(plugin = "org.jlleitschuh.gradle.ktlint")
    apply(plugin = "io.gitlab.arturbosch.detekt")
    apply(plugin = "jacoco")

    group = "com.matoo"
    version = "0.0.1-SNAPSHOT"

    repositories {
        mavenCentral()
    }

    tasks.withType<Test> {
        useJUnitPlatform()
        // Tests skipped without their server must not count as up to date once it is there. Only whether it is set: URLs hold passwords.
        for (name in listOf("TEST_DATABASE_URL", "TEST_REDIS_URL", "TEST_AMQP_URL", "TEST_OPENSEARCH_URL")) {
            inputs.property(name, providers.environmentVariable(name).isPresent)
        }
        finalizedBy("jacocoTestReport")
    }

    // XML coverage for SonarQube (sonar.coverage.jacoco.xmlReportPaths default location).
    tasks.withType<JacocoReport>().configureEach {
        reports { xml.required.set(true) }
    }

    // Pin the ktlint tool to a Kotlin 2.2-compatible release (bundled default aside),
    // so the isolated worker never resolves an older ktlint that references the
    // removed Kotlin lexer token HEADER_KEYWORD.
    extensions.configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
        version.set("1.8.0")
    }

    // Quality gate: detekt shares a single tuned config and hangs off `check` (ktlint plugin wires
    // ktlintCheck into check automatically). All findings are resolved in-code (fixes or scoped
    // @Suppress with a reason), so there is no baseline to absorb debt.
    extensions.configure<io.gitlab.arturbosch.detekt.extensions.DetektExtension> {
        buildUponDefaultConfig = true
        config.setFrom(rootProject.files("config/detekt/detekt.yml"))
    }

    tasks.withType<io.gitlab.arturbosch.detekt.Detekt>().configureEach {
        jvmTarget = "21"
    }
    tasks.withType<io.gitlab.arturbosch.detekt.DetektCreateBaselineTask>().configureEach {
        jvmTarget = "21"
    }

    // detekt 1.23.8 is compiled against Kotlin 2.0.21 and hard-fails if a newer
    // kotlin-compiler-embeddable is on its isolated classpath. The Kotlin/Spring plugins
    // register a resolution rule (in afterEvaluate) forcing org.jetbrains.kotlin:* to
    // the project Kotlin version, overriding detekt-cli's own `strictly 2.0.21`. We register our own
    // eachDependency rule *after* theirs (also in afterEvaluate) so it wins, pinning the
    // detekt tool classpath back to the version detekt supports.
    afterEvaluate {
        // ktlint 1.8.0 links against kotlin-compiler-embeddable 2.2.21 and breaks on a newer one.
        configurations.matching { it.name.startsWith("ktlint") }.configureEach {
            resolutionStrategy.eachDependency {
                if (requested.group == "org.jetbrains.kotlin") {
                    useVersion("2.2.21")
                    because("ktlint 1.8.0 must run on the Kotlin it was compiled against")
                }
            }
        }
        configurations.matching { it.name == "detekt" }.configureEach {
            resolutionStrategy.eachDependency {
                if (requested.group == "org.jetbrains.kotlin") {
                    useVersion("2.0.21")
                    because("detekt 1.23.8 must run on the Kotlin it was compiled against")
                }
            }
        }
    }
}
