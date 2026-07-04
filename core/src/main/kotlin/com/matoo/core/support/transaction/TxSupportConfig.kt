package com.matoo.core.support.transaction

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.transaction.PlatformTransactionManager

/**
 * Registers the [TxExecutor] bean for JPA services.
 *
 * Import this explicitly from a service's `*ModuleConfig` (`@Import(TxSupportConfig::class)`).
 * It is intentionally not `@Component`-scanned: services only scan their own base package,
 * and core beans are wired through ModuleConfig `@Import`. DB-less contexts
 * (gateway/eureka/auth) must not import this — they have no [PlatformTransactionManager].
 */
@Configuration
class TxSupportConfig {
    @Bean
    fun txExecutor(transactionManager: PlatformTransactionManager): TxExecutor =
        SpringTxExecutor(transactionManager)
}
