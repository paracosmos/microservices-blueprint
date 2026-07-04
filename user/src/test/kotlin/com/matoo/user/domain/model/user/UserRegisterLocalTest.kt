package com.matoo.user.domain.model.user

import com.matoo.user.domain.model.provider.Provider
import com.matoo.user.domain.model.provider.ProviderKey
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * 보안 회귀 테스트(결함 1): 재가입 시 비밀번호 덮어쓰기(계정 탈취) 방지.
 *
 * 과거에는 registerLocal 이 기존 LOCAL 비밀번호를 무조건 덮어써, 익명 재가입 요청으로
 * 남의 계정 비밀번호를 재설정할 수 있었다. 수정 후 도메인 불변식은 LOCAL provider 가
 * 이미 있으면 registerLocal 을 거부하고 비밀번호를 절대 변경하지 않는다.
 *
 * 외부 인프라가 필요 없는 순수 도메인 단위 테스트다.
 */
class UserRegisterLocalTest {
    @Test
    fun `registerLocal on a fresh account sets password and adds LOCAL provider`() {
        val user = User.create(userId = "u-1", email = "a@example.com", name = "kim")

        user.registerLocal(encodedPassword = "ENC_NEW")

        assertEquals("ENC_NEW", user.encodedPassword())
        assertTrue(user.hasProvider(ProviderKey.LOCAL))
    }

    @Test
    fun `registerLocal twice is rejected and never overwrites the existing password`() {
        val user = User.create(userId = "u-2", email = "b@example.com", name = null)
        user.registerLocal(encodedPassword = "ENC_ORIGINAL")

        val ex =
            assertFailsWith<IllegalArgumentException> {
                user.registerLocal(encodedPassword = "ENC_ATTACKER")
            }

        assertEquals("local provider already registered", ex.message)
        // 핵심: 두 번째 등록 시도가 실패해도 원래 비밀번호는 절대 바뀌지 않는다.
        assertEquals("ENC_ORIGINAL", user.encodedPassword())
    }

    @Test
    fun `registerLocal on an account that already has a LOCAL provider keeps the stored password`() {
        // retrieve 로 이미 LOCAL 비밀번호를 보유한 계정을 복원한다(계정 탈취 시나리오 재현).
        val existingLocal =
            Provider(
                providerId = "p-1",
                providerKey = ProviderKey.LOCAL,
                providerUid = "u-3",
            )
        val user =
            User.retrieve(
                userId = "u-3",
                email = "c@example.com",
                password = "ENC_STORED",
                name = null,
                createdAt = Instant.now(),
                providers = setOf(existingLocal),
            )

        assertFailsWith<IllegalArgumentException> {
            user.registerLocal(encodedPassword = "ENC_ATTACKER")
        }

        assertEquals("ENC_STORED", user.encodedPassword())
    }
}
