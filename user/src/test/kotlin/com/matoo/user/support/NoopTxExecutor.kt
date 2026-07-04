package com.matoo.user.support

import com.matoo.core.support.transaction.TxExecutor

/**
 * 인프라 없이 서비스 단위 테스트를 돌리기 위한 동기 no-op TxExecutor.
 * tx/readTx 가 블록을 그대로 실행하므로 예외 전파·"save 미호출" 단언 등 기존 검증 의미가 불변이다.
 */
class NoopTxExecutor : TxExecutor {
    override suspend fun <T> tx(block: () -> T): T = block()

    override suspend fun <T> readTx(block: () -> T): T = block()
}
