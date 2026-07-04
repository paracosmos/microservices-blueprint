package com.matoo.core.support.transaction

/**
 * Programmatic transaction boundary for suspend application services.
 *
 * `@Transactional`(ThreadLocal) cannot cross a coroutine suspension point, so
 * suspend services inject this executor to atomize a group of blocking JPA port
 * calls inside a single transaction. The block runs on [kotlinx.coroutines.Dispatchers.IO]
 * (a single thread/connection/transaction), so it must contain only non-suspend
 * port calls — external I/O (S3/Redis/WebClient/email/push) stays outside the block.
 */
interface TxExecutor {
    suspend fun <T> tx(block: () -> T): T

    suspend fun <T> readTx(block: () -> T): T
}
