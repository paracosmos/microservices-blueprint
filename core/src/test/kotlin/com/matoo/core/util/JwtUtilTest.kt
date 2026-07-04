package com.matoo.core.util

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 순수 단위 테스트(Spring 미로딩): JwtUtil 의 생성↔검증 라운드트립과 방어 동작을 검증한다.
 *
 * ES256 키는 네트워크/파일 없이 런타임에 생성한다. JwtUtil.getPublicKeyFromString/
 * getPrivateKeyFromString 은 PEM 헤더와 공백을 제거 후 Base64 디코드하므로,
 * 헤더 없는 raw Base64(X509 public / PKCS8 private)를 그대로 넣어도 동작한다.
 */
class JwtUtilTest {
    private val ttl = 60 * 1000L // 1분

    private fun generateKeyPair(): KeyPair =
        KeyPairGenerator
            .getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()

    private fun KeyPair.publicPem(): String = Base64.getEncoder().encodeToString(public.encoded)

    private fun KeyPair.privatePem(): String = Base64.getEncoder().encodeToString(private.encoded)

    @Test
    fun `generate then validate round-trips true`() {
        val kp = generateKeyPair()
        val token = JwtUtil.generateToken(subject = "user-1", privateKeyString = kp.privatePem(), ttl = ttl)

        assertTrue(JwtUtil.validateToken(token, kp.publicPem()))
    }

    @Test
    fun `expired token is rejected`() {
        val kp = generateKeyPair()
        // ttl 음수 → 이미 과거에 만료된 토큰
        val token = JwtUtil.generateToken(subject = "user-1", privateKeyString = kp.privatePem(), ttl = -1000L)

        assertFalse(JwtUtil.validateToken(token, kp.publicPem()))
    }

    @Test
    fun `tampered token is rejected`() {
        val kp = generateKeyPair()
        val token = JwtUtil.generateToken(subject = "user-1", privateKeyString = kp.privatePem(), ttl = ttl)

        val parts = token.split(".")
        val tampered = parts[0] + "." + parts[1].dropLast(2) + "XX" + "." + parts[2]

        assertFalse(JwtUtil.validateToken(tampered, kp.publicPem()))
    }

    @Test
    fun `token signed by another key is rejected`() {
        val keyA = generateKeyPair()
        val keyB = generateKeyPair()
        val token = JwtUtil.generateToken(subject = "user-1", privateKeyString = keyA.privatePem(), ttl = ttl)

        // keyA 로 서명했으나 keyB 공개키로 검증 → 서명 불일치
        assertFalse(JwtUtil.validateToken(token, keyB.publicPem()))
    }

    @Test
    fun `getClaims extracts subject and custom claim`() {
        val kp = generateKeyPair()
        val token =
            JwtUtil.generateToken(
                subject = "user-42",
                privateKeyString = kp.privatePem(),
                claims = mapOf("email" to "user@example.com"),
                ttl = ttl,
            )

        val claims = JwtUtil.getClaims(token, kp.publicPem())

        assertEquals("user-42", claims.subject)
        assertEquals("user@example.com", claims["email"])
    }

    @Test
    fun `invalid PEM makes key parsing fail and validateToken false`() {
        val kp = generateKeyPair()
        val token = JwtUtil.generateToken(subject = "user-1", privateKeyString = kp.privatePem(), ttl = ttl)

        // getPublicKeyFromString 은 잘못된 입력에서 예외를 전파한다(try/catch 없음).
        assertFails { JwtUtil.getPublicKeyFromString("not-a-valid-base64-!!!") }
        // validateToken 은 내부에서 파싱 예외를 잡아 false 를 반환한다.
        assertFalse(JwtUtil.validateToken(token, "not-a-valid-base64-!!!"))
    }
}
