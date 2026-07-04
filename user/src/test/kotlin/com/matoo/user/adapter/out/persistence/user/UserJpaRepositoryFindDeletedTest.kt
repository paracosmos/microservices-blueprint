package com.matoo.user.adapter.out.persistence.user

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.ActiveProfiles
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * findDeletedUserIdByEmail 의 native 쿼리 동작을 H2 로 검증한다(계획서 §2.4).
 *
 * @SQLRestriction("deleted_at IS NULL") 때문에 일반 파인더는 탈퇴 행을 못 본다. 복구 흐름은
 * 탈퇴 계정만 대상으로 해야 하므로, native SELECT 가 deleted_at IS NOT NULL 인 행만 반환하고
 * 활성/미존재 이메일엔 null 을 돌려주는지(→ 발송 없음 → 계정 열거 누출 없음) 확인한다.
 *
 * DB 설정은 공용 `test` 프로파일(application-test.yml)을 재사용한다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class UserJpaRepositoryFindDeletedTest {
    @TestConfiguration
    class ObjectMapperTestConfig {
        @Bean
        fun objectMapper(): ObjectMapper = ObjectMapper()
    }

    @Autowired
    lateinit var userRepository: UserJpaRepository

    private fun newUser(
        userId: String,
        email: String,
    ) = UserEntity(
        userId = userId,
        email = email,
        name = null,
        password = "enc:pw",
        createdAt = Instant.now(),
    )

    @Test
    fun `findDeletedUserIdByEmail returns the userId for a soft-deleted account`() {
        userRepository.save(newUser("user-deleted", "gone@example.com"))
        userRepository.softDeleteById("user-deleted")
        // 일반 파인더로는 안 보인다(전제).
        assertNull(userRepository.findByUserId("user-deleted"))

        assertEquals("user-deleted", userRepository.findDeletedUserIdByEmail("gone@example.com"))
    }

    @Test
    fun `findDeletedUserIdByEmail returns null for an active account`() {
        userRepository.save(newUser("user-active", "active@example.com"))

        // 활성 계정은 복구 대상이 아니다 → null(발송 없음 → 열거 누출 없음).
        assertNull(userRepository.findDeletedUserIdByEmail("active@example.com"))
    }

    @Test
    fun `findDeletedUserIdByEmail returns null for an unknown email`() {
        assertNull(userRepository.findDeletedUserIdByEmail("nobody@example.com"))
    }

    @Test
    fun `findDeletedUserIdByEmail returns null after the account is restored`() {
        userRepository.save(newUser("user-x", "x@example.com"))
        userRepository.softDeleteById("user-x")
        assertEquals("user-x", userRepository.findDeletedUserIdByEmail("x@example.com"))

        // restore 후에는 활성 상태가 되어 다시 복구 대상에서 빠진다.
        assertEquals(1, userRepository.restoreByUserId("user-x"))
        assertNull(userRepository.findDeletedUserIdByEmail("x@example.com"))
    }
}
