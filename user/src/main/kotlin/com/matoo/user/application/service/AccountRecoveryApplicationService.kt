package com.matoo.user.application.service

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.port.`in`.AccountRecoveryUseCase
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.out.RecoveryCodeStorePort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.recovery.RecoveryCode
import com.matoo.user.infrastructure.config.recovery.RecoveryProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 익명 탈퇴 계정 복구 오케스트레이션.
 *
 * 트랜잭션 규약: DB 작업은 tx/readTx 블록 안, Redis(코드 저장)·이메일 발송은 블록 밖.
 * 열거 방지: 요청은 항상 no-op 여부와 무관하게 정상 종료(균일 202 는 컨트롤러), 제출 실패는
 * 원인 불문 동일한 DomainException(BAD_REQUEST) 로 던진다. 탈퇴 계정 분기의 코드 발급·발송은
 * fire-and-forget 코루틴으로 응답 경로에서 분리해, 응답 지연 차이로 계정 존재가 추론되는
 * 타이밍 사이드채널까지 막는다.
 */
@Service
class AccountRecoveryApplicationService(
    private val userQueryPort: UserQueryPort,
    private val recoveryCodeStorePort: RecoveryCodeStorePort,
    private val emailUseCase: EmailUseCase,
    private val txExecutor: TxExecutor,
    private val recoveryProperties: RecoveryProperties,
    private val recoveryScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : AccountRecoveryUseCase {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override suspend fun requestRecovery(email: String) {
        // 탈퇴 계정이 아니면(미존재/활성 포함) 아무 것도 하지 않는다 — 발송 유무로 계정을 식별당하지 않도록.
        val userId = txExecutor.readTx { userQueryPort.findDeletedUserIdByEmail(email) }
        if (userId == null) {
            return
        }

        // 코드 발급·발송은 응답 경로 밖(fire-and-forget) — 계정 유무와 무관하게 응답 시간 균일.
        recoveryScope.launch {
            runCatching {
                val rawCode = RecoveryCode.generate(recoveryProperties.codeLength)
                val codeHash = RecoveryCode.hash(rawCode)
                // Redis 저장·이메일 발송은 tx 밖.
                recoveryCodeStorePort.issue(email, codeHash)
                emailUseCase.sendAccountRecoveryMail(to = email, code = rawCode)
            }.onFailure {
                // 발급/발송 실패해도 응답은 이미 균일하게 반환됨. 코드는 TTL 만료로 자연 정리된다.
                logger.error("Failed to issue/send account recovery code", it)
            }
        }
    }

    override suspend fun confirmRecovery(
        email: String,
        code: String,
    ) {
        val storedHash = recoveryCodeStorePort.find(email) ?: fail()

        val attempts = recoveryCodeStorePort.incrementAttempts(email)
        if (attempts > recoveryProperties.maxAttempts) {
            recoveryCodeStorePort.invalidate(email)
            fail()
        }

        val normalized = code.trim().uppercase()
        if (!RecoveryCode.matches(normalized, storedHash)) {
            fail()
        }

        val userId = txExecutor.readTx { userQueryPort.findDeletedUserIdByEmail(email) } ?: fail()

        // 복구는 원자적으로. Redis 무효화는 tx 밖(일회성 소모).
        txExecutor.tx { userQueryPort.restoreByUserId(userId) }
        recoveryCodeStorePort.invalidate(email)
    }

    // 모든 실패를 동일한 예외로 수렴시켜 활성/탈퇴/미존재를 구분당하지 않게 한다.
    private fun fail(): Nothing = throw DomainException(ErrorCode.BAD_REQUEST, "INVALID_RECOVERY_REQUEST")
}
