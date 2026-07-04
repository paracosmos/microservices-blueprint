package com.matoo.user.application.port.out

/**
 * 복구 코드 저장소(단기 TTL·일회성·시도 카운터) 포트.
 *
 * 구현은 Redis 어댑터. TTL·최대 시도 임계값 자체는 어댑터/프로퍼티가 소유하고,
 * 애플리케이션 서비스는 이 포트를 통해서만 저장소에 접근한다.
 */
interface RecoveryCodeStorePort {
    /** 코드 해시를 TTL 과 함께 저장한다(재요청 시 덮어쓰기, 기존 시도 카운터 초기화). */
    suspend fun issue(
        email: String,
        codeHash: String,
    )

    /** 저장된 코드 해시를 반환한다. 만료/미발급이면 null. */
    suspend fun find(email: String): String?

    /** 시도 횟수를 1 증가시키고 증가 후 값을 반환한다(코드와 동일 TTL). */
    suspend fun incrementAttempts(email: String): Long

    /** 코드와 시도 카운터를 즉시 삭제한다(일회성 소모/시도 초과). */
    suspend fun invalidate(email: String)
}
