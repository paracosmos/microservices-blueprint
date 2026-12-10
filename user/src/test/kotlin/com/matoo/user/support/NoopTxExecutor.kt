package com.matoo.user.support

import com.matoo.core.support.transaction.TxExecutor

/**
 * Synchronous no-op TxExecutor for running service unit tests without infrastructure.
 * tx/readTx run the block as is, so existing checks (exception propagation, "save not called" assertions) keep their meaning.
 */
class NoopTxExecutor : TxExecutor {
    override suspend fun <T> tx(block: () -> T): T = block()

    override suspend fun <T> readTx(block: () -> T): T = block()
}
