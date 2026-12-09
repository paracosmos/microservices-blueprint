package com.matoo.core.arch

import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods

/**
 * Shared hexagonal architecture rules, parameterised by a service base package
 * (e.g. `com.matoo.auth`). Enforces the AGENTS.md conventions:
 *
 *  - dependency direction: adapter -> application(port) -> domain
 *  - domain purity: no Spring / JPA in the domain layer
 *  - transaction boundaries live in application services, never in persistence adapters
 *
 * The rules are package-relative to [basePackage], so each service supplies its own.
 * They were measured to have zero violations against current code, so they gate new
 * code without touching production sources (no baseline/freeze needed here).
 */
object HexagonalArchRules {
    /** Imports only the service's production classes (tests excluded) for analysis. */
    fun importProductionClasses(basePackage: String): JavaClasses =
        ClassFileImporter()
            .withImportOption(ImportOption.DoNotIncludeTests())
            .withImportOption(excludeSpringAotOutput)
            .importPackages(basePackage)

    // The GraalVM plugin runs Spring AOT, which generates bean registration code
    // (classes/java/aot*, generated/aot*Classes) that wires every layer by design.
    private val excludeSpringAotOutput =
        ImportOption { location ->
            !location.contains("/classes/java/aot") &&
                !location.contains("/generated/aot")
        }

    // allowEmptyShould(true): these rules are shared across services with different
    // layer footprints (e.g. auth has no adapter.out.persistence package), so a rule
    // matching zero classes is legitimate and must not fail the build.

    /** application (incl. port/out) must not reach outward into adapter. */
    fun applicationShouldNotDependOnAdapter(basePackage: String): ArchRule =
        noClasses()
            .that()
            .resideInAPackage("$basePackage.application..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage("$basePackage.adapter..")
            .because("dependency direction is adapter -> application(port) -> domain")
            .allowEmptyShould(true)

    /** domain is the innermost layer: it must not know about application or adapter. */
    fun domainShouldNotDependOnOuterLayers(basePackage: String): ArchRule =
        noClasses()
            .that()
            .resideInAPackage("$basePackage.domain..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("$basePackage.application..", "$basePackage.adapter..")
            .because("dependency direction is adapter -> application(port) -> domain")
            .allowEmptyShould(true)

    /** domain types stay pure Kotlin — no Spring or JPA leakage. */
    fun domainShouldBeFrameworkFree(basePackage: String): ArchRule =
        noClasses()
            .that()
            .resideInAPackage("$basePackage.domain..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("org.springframework..", "jakarta.persistence..")
            .because("domain must remain framework-agnostic (no Spring/JPA)")
            .allowEmptyShould(true)

    /** Persistence out-adapters must not declare transaction boundaries (class-level). */
    fun persistenceAdapterClassesShouldNotBeTransactional(basePackage: String): ArchRule =
        noClasses()
            .that()
            .resideInAPackage("$basePackage.adapter.out.persistence..")
            .should()
            .beAnnotatedWith("org.springframework.transaction.annotation.Transactional")
            .because("transaction boundaries belong in application services, not adapters")
            .allowEmptyShould(true)

    /** Persistence out-adapters must not declare transaction boundaries (method-level). */
    fun persistenceAdapterMethodsShouldNotBeTransactional(basePackage: String): ArchRule =
        noMethods()
            .that()
            .areDeclaredInClassesThat()
            .resideInAPackage("$basePackage.adapter.out.persistence..")
            .should()
            .beAnnotatedWith("org.springframework.transaction.annotation.Transactional")
            .because("transaction boundaries belong in application services, not adapters")
            .allowEmptyShould(true)

    /** Every rule, ready to be checked against [importProductionClasses]. */
    fun allRules(basePackage: String): List<ArchRule> =
        listOf(
            applicationShouldNotDependOnAdapter(basePackage),
            domainShouldNotDependOnOuterLayers(basePackage),
            domainShouldBeFrameworkFree(basePackage),
            persistenceAdapterClassesShouldNotBeTransactional(basePackage),
            persistenceAdapterMethodsShouldNotBeTransactional(basePackage),
        )
}
