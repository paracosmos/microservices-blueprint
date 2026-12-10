package com.matoo.board.testsupport

import com.matoo.core.support.transaction.TxExecutor

/**
 * No-op TxExecutor for application service unit tests without infrastructure.
 * tx/readTx run the block synchronously at once, so existing checks (exception propagation, "save not called") keep their meaning.
 */
class NoopTxExecutor : TxExecutor {
    override suspend fun <T> tx(block: () -> T): T = block()

    override suspend fun <T> readTx(block: () -> T): T = block()
}
