package com.matoo.auth

import com.matoo.core.arch.HexagonalArchRules
import org.junit.jupiter.api.Test

/**
 * Enforces the hexagonal conventions (dependency direction, domain purity,
 * no @Transactional on persistence adapters) for the auth module. Rules are
 * defined once in core testFixtures and applied here with the auth base package.
 */
class ArchitectureTest {

    private val basePackage = "com.matoo.auth"
    private val classes = HexagonalArchRules.importProductionClasses(basePackage)

    @Test
    fun `hexagonal architecture rules hold`() {
        HexagonalArchRules.allRules(basePackage).forEach { it.check(classes) }
    }
}
