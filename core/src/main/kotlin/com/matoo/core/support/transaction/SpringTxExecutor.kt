package com.matoo.core.support.transaction

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate

/**
 * Production [TxExecutor] backed by [TransactionTemplate].
 *
 * `withContext(ioDispatcher)` offloads the blocking JPA work to the IO pool and,
 * inside it, opens a synchronous transaction via [TransactionTemplate.execute]. The
 * whole block runs on one thread/connection/transaction, so atomicity holds.
 *
 * [TransactionTemplate] rolls back on RuntimeException/Error and commits on checked
 * exceptions; every failure path in this codebase is unchecked, so rollback triggers
 * correctly. Do not swallow exceptions inside the block — a caught-then-returned
 * exception commits.
 */
class SpringTxExecutor(
    transactionManager: PlatformTransactionManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : TxExecutor {
    private val write = TransactionTemplate(transactionManager)
    private val read = TransactionTemplate(transactionManager).apply { isReadOnly = true }

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T> tx(block: () -> T): T = withContext(ioDispatcher) { write.execute { block() } as T }

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T> readTx(block: () -> T): T = withContext(ioDispatcher) { read.execute { block() } as T }
}
