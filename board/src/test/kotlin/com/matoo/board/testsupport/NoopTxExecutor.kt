package com.matoo.board.testsupport

import com.matoo.core.support.transaction.TxExecutor

/**
 * 인프라 없는 application 서비스 단위 테스트용 no-op TxExecutor.
 * tx/readTx 가 블록을 동기적으로 즉시 실행하므로 예외 전파·"save 미호출" 등 기존 검증 의미는 불변이다.
 */
class NoopTxExecutor : TxExecutor {
    override suspend fun <T> tx(block: () -> T): T = block()

    override suspend fun <T> readTx(block: () -> T): T = block()
}
