package com.matoo.user.domain.model.recovery

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * 탈퇴 계정 복구용 일회성 인증 코드의 순수 도메인 로직.
 *
 * Spring/JPA 의존 없이 코드 생성/해시/대조만 담당한다. 저장(TTL·시도 카운터)과
 * 발송은 어댑터/애플리케이션 서비스의 관심사다.
 *
 * - 코드 형식: Crockford Base32(혼동 문자 I, L, O, U 제외)에서 SecureRandom 으로 추출.
 *   문자셋 크기 32 는 256 의 약수라 바이트 모듈로가 균일 분포(모듈로 편향 없음).
 * - 저장은 원문이 아닌 SHA-256 해시로 한다(저장소 유출 시 코드 노출 방지).
 * - 대조는 MessageDigest.isEqual 로 상수 시간 비교해 타이밍 사이드채널을 줄인다.
 */
object RecoveryCode {
    // Crockford Base32: 숫자 0-9 + 대문자에서 I, L, O, U 를 제외한 32 문자.
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    // 부호 있는 Byte 를 0..255 로 펴는 마스크.
    private const val BYTE_MASK = 0xFF

    private val secureRandom = SecureRandom()

    fun generate(length: Int): String {
        require(length > 0) { "recovery code length must be positive" }
        val buffer = ByteArray(length)
        secureRandom.nextBytes(buffer)
        val sb = StringBuilder(length)
        for (b in buffer) {
            sb.append(ALPHABET[(b.toInt() and BYTE_MASK) % ALPHABET.length])
        }
        return sb.toString()
    }

    fun hash(raw: String): String {
        val digest =
            MessageDigest
                .getInstance("SHA-256")
                .digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun matches(
        raw: String,
        storedHash: String,
    ): Boolean {
        val computed = hash(raw).toByteArray(Charsets.UTF_8)
        val stored = storedHash.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(computed, stored)
    }
}
