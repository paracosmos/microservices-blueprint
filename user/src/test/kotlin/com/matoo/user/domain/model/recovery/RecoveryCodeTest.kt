package com.matoo.user.domain.model.recovery

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * RecoveryCode 순수 도메인 로직 검증(Spring/JPA 미로딩).
 *
 * - generate: 요청 길이·Crockford Base32 문자셋(혼동 문자 I,L,O,U 제외) 준수
 * - hash: 동일 입력 결정성 + SHA-256(64 hex) + 입력 상이 시 해시 상이
 * - matches: 정답 일치/오답 불일치, 대소문자 구분(정규화는 서비스 책임)
 */
class RecoveryCodeTest {

    private val alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toSet()

    @Test
    fun `generate produces a code of the requested length`() {
        assertEquals(8, RecoveryCode.generate(8).length)
        assertEquals(1, RecoveryCode.generate(1).length)
        assertEquals(16, RecoveryCode.generate(16).length)
    }

    @Test
    fun `generate uses only Crockford Base32 characters without confusables`() {
        // 여러 번 생성해 문자셋 위반이 없는지 확인(무작위 표본).
        repeat(200) {
            val code = RecoveryCode.generate(8)
            assertTrue(code.all { it in alphabet }, "unexpected char in $code")
            // 혼동 문자는 절대 나오면 안 된다.
            assertTrue(code.none { it in "ILOU" }, "confusable char in $code")
        }
    }

    @Test
    fun `generate rejects a non-positive length`() {
        assertFailsWith<IllegalArgumentException> { RecoveryCode.generate(0) }
        assertFailsWith<IllegalArgumentException> { RecoveryCode.generate(-1) }
    }

    @Test
    fun `hash is deterministic and produces a 64-char SHA-256 hex`() {
        val h1 = RecoveryCode.hash("ABCD1234")
        val h2 = RecoveryCode.hash("ABCD1234")

        assertEquals(h1, h2, "same input must hash identically")
        assertEquals(64, h1.length, "SHA-256 hex is 64 chars")
        assertTrue(h1.all { it in "0123456789abcdef" }, "hex only")
    }

    @Test
    fun `hash differs for different inputs`() {
        assertFalse(RecoveryCode.hash("ABCD1234") == RecoveryCode.hash("ABCD1235"))
    }

    @Test
    fun `matches is true for the correct code and false otherwise`() {
        val raw = "ABCD1234"
        val stored = RecoveryCode.hash(raw)

        assertTrue(RecoveryCode.matches(raw, stored))
        assertFalse(RecoveryCode.matches("WRONG567", stored))
        // 해시 대조는 대소문자를 구분한다(정규화는 애플리케이션 서비스에서 uppercase 로 수행).
        assertFalse(RecoveryCode.matches("abcd1234", stored))
    }
}
