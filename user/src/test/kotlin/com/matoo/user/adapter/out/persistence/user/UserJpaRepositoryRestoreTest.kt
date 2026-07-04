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
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * 보안 회귀 테스트(결함 2): 계정 복구는 호출자 본인(userId) 계정으로만 한정되어야 한다.
 *
 * 과거에는 임의 이메일을 body 로 받아 무인가로 되살리는 restoreByEmail 경로가 있었다.
 * 수정 후 restoreByUserId(userId) 는 지정한 userId 의 soft-delete 행만 되살리고,
 * 다른 사용자의 계정은 건드리지 않는다. @SQLRestriction("deleted_at IS NULL") 을 우회하는
 * native update 의 실제 동작을 H2 로 검증한다.
 *
 * DB 설정은 공용 `test` 프로파일(application-test.yml)을 재사용한다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class UserJpaRepositoryRestoreTest {
    /**
     * UserApplication 이 @Import(UserModuleConfig) 를 통해 core 의 GlobalExceptionHandler
     * (ObjectMapper 의존)를 명시적으로 등록하므로, JPA 슬라이스에도 이 빈이 로드된다.
     * 슬라이스에는 Jackson 자동설정이 없어 ObjectMapper 가 없으니, 오프라인 결정론을 위해
     * 테스트에서 최소 ObjectMapper 만 공급한다(웹/네트워크 의존 없음).
     */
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
    fun `restoreByUserId revives only the caller's own soft-deleted account`() {
        userRepository.save(newUser("user-a", "a@example.com"))
        userRepository.save(newUser("user-b", "b@example.com"))
        // 두 계정 모두 탈퇴(soft-delete).
        userRepository.softDeleteById("user-a")
        userRepository.softDeleteById("user-b")
        assertNull(userRepository.findByUserId("user-a"), "precondition: user-a is soft-deleted")
        assertNull(userRepository.findByUserId("user-b"), "precondition: user-b is soft-deleted")

        val affected = userRepository.restoreByUserId("user-a")

        // 정확히 본인 1행만 복구된다.
        assertEquals(1, affected)
        assertNotNull(userRepository.findByUserId("user-a"), "own account must be restored")
        // 타인 계정은 복구되지 않고 여전히 탈퇴 상태여야 한다(무인가 복구 차단).
        assertNull(userRepository.findByUserId("user-b"), "another user's account must stay deleted")
    }

    @Test
    fun `restoreByUserId is a no-op for an account that is not soft-deleted`() {
        userRepository.save(newUser("user-c", "c@example.com"))

        // deleted_at is not null 조건에 걸리는 행이 없어 0행 갱신.
        assertEquals(0, userRepository.restoreByUserId("user-c"))
        assertNotNull(userRepository.findByUserId("user-c"))
    }

    @Test
    fun `restoreByUserId affects no rows for an unknown userId`() {
        assertEquals(0, userRepository.restoreByUserId("no-such-user"))
    }
}
