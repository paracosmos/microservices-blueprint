package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.application.model.LocalSignupCommand
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.provider.Provider
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.user.User
import com.matoo.user.support.NoopTxExecutor
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.security.crypto.password.PasswordEncoder
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * 보안 회귀 테스트(결함 1): signupLocal 은 이미 활성 계정이 존재하는 이메일을 CONFLICT 로 거부하고,
 * 그 과정에서 기존 계정의 비밀번호를 절대 저장/덮어쓰지 않아야 한다.
 *
 * port/out 을 손수 작성한 fake 로 대체한 application 서비스 단위 테스트다(외부 인프라 불필요).
 * 목킹 프레임워크 대신 fake 를 쓴 이유: suspend + withContext 경로를 결정론적으로 검증하고,
 * "save 가 호출되지 않았음"을 명시적으로 기록하기 위함.
 */
class UserApplicationServiceSignupLocalTest {
    /** 요청 raw password 를 "enc:" 접두로 인코딩하는 결정론적 fake. */
    private class FakePasswordEncoder : PasswordEncoder {
        override fun encode(rawPassword: CharSequence?): String = "enc:$rawPassword"

        override fun matches(
            rawPassword: CharSequence?,
            encodedPassword: String?,
        ): Boolean = encodedPassword == "enc:$rawPassword"
    }

    /** findByEmail 결과를 주입하고 save 호출을 기록하는 fake. */
    private class FakePorts(
        private val existing: User?,
    ) : UserQueryPort,
        UserCommandPort {
        val saved = mutableListOf<User>()

        override fun findByEmail(email: String): User? = existing?.takeIf { it.email == email }

        override fun findById(id: IdType): User? = existing?.takeIf { it.userId == id }

        override fun existsByEmail(email: String): Boolean = existing?.email == email

        override fun restoreByUserId(userId: IdType): Int = 0

        override fun findDeletedUserIdByEmail(email: String): IdType? = null

        override fun save(data: User): User = data.also { saved.add(it) }

        override fun deleteById(id: IdType) {}
    }

    private fun service(ports: FakePorts) = UserApplicationService(ports, ports, FakePasswordEncoder(), NoopTxExecutor())

    @Test
    fun `signupLocal rejects an already-registered active email with 409 CONFLICT`() {
        val existing =
            User.retrieve(
                userId = "u-existing",
                email = "taken@example.com",
                password = "enc:ORIGINAL",
                name = null,
                createdAt = Instant.now(),
                providers = setOf(Provider(providerId = "p-1", providerKey = ProviderKey.LOCAL, providerUid = "u-existing")),
            )
        val ports = FakePorts(existing)

        val ex =
            assertFailsWith<DomainException> {
                runBlocking {
                    service(ports).signupLocal(
                        LocalSignupCommand(email = "taken@example.com", password = "newpass1!", name = "attacker"),
                    )
                }
            }

        assertEquals(ErrorCode.CONFLICT, ex.errorCode)
        assertTrue(ex.message?.contains("EMAIL_ALREADY_REGISTERED") == true)
        // 핵심: 충돌 시 어떤 저장도 발생하지 않아 기존 비밀번호가 보존된다.
        assertTrue(ports.saved.isEmpty(), "save must not be called when the email already exists")
        assertEquals("enc:ORIGINAL", existing.encodedPassword())
    }

    @Test
    fun `signupLocal saves a new local user when the email is free`() {
        val ports = FakePorts(existing = null)

        val result =
            runBlocking {
                service(ports).signupLocal(
                    LocalSignupCommand(email = "fresh@example.com", password = "secret12!", name = "kim"),
                )
            }

        assertTrue(result)
        assertEquals(1, ports.saved.size)
        val saved = ports.saved.single()
        assertEquals("fresh@example.com", saved.email)
        assertTrue(saved.hasProvider(ProviderKey.LOCAL))
        assertEquals("enc:secret12!", saved.encodedPassword())
    }
}
