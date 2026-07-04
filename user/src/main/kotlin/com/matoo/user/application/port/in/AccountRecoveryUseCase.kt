package com.matoo.user.application.port.`in`

interface AccountRecoveryUseCase {
    /**
     * 탈퇴 계정 복구 요청. 탈퇴 계정이 존재하면 코드 발급(Redis TTL)·이메일 발송을 수행하고,
     * 존재하지 않거나 활성 계정이면 아무 것도 하지 않는다(균일 응답은 어댑터가 반환 — 계정 열거 방지).
     */
    suspend fun requestRecovery(email: String)

    /**
     * 복구 코드 제출. 코드 대조·일회성 소모·시도 제한을 거쳐 통과하면 계정을 복구한다.
     * 실패는 원인 불문 균일하게 [com.matoo.core.support.exception.DomainException] BAD_REQUEST 로 던진다.
     */
    suspend fun confirmRecovery(
        email: String,
        code: String,
    )
}
