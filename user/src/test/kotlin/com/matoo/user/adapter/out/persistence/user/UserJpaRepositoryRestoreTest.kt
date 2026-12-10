package com.matoo.user.adapter.out.persistence.user

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.ActiveProfiles
import tools.jackson.databind.ObjectMapper
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Security regression test (defect 2): account recovery must be limited to the caller's own (userId) account.
 *
 * There used to be a restoreByEmail path that revived any email given in the body without authorization.
 * After the fix, restoreByUserId(userId) revives only the given userId's soft-deleted row
 * and does not touch other users' accounts. Checks on H2 the real behaviour of the native update that
 * bypasses @SQLRestriction("deleted_at IS NULL").
 *
 * The database setup reuses the shared `test` profile (application-test.yml).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class UserJpaRepositoryRestoreTest {
    /**
     * UserApplication explicitly registers core's GlobalExceptionHandler (which needs ObjectMapper)
     * through @Import(UserModuleConfig), so the JPA slice loads that bean too.
     * The slice has no Jackson auto-configuration and so no ObjectMapper; for offline determinism
     * the test supplies a minimal ObjectMapper only (no web or network dependency).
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
        // Both accounts withdraw (soft-delete).
        userRepository.softDeleteById("user-a")
        userRepository.softDeleteById("user-b")
        assertNull(userRepository.findByUserId("user-a"), "precondition: user-a is soft-deleted")
        assertNull(userRepository.findByUserId("user-b"), "precondition: user-b is soft-deleted")

        val affected = userRepository.restoreByUserId("user-a")

        // Exactly the caller's one row is restored.
        assertEquals(1, affected)
        assertNotNull(userRepository.findByUserId("user-a"), "own account must be restored")
        // The other account is not restored and stays withdrawn (blocks unauthorized recovery).
        assertNull(userRepository.findByUserId("user-b"), "another user's account must stay deleted")
    }

    @Test
    fun `restoreByUserId is a no-op for an account that is not soft-deleted`() {
        userRepository.save(newUser("user-c", "c@example.com"))

        // No row matches deleted_at is not null, so 0 rows are updated.
        assertEquals(0, userRepository.restoreByUserId("user-c"))
        assertNotNull(userRepository.findByUserId("user-c"))
    }

    @Test
    fun `restoreByUserId affects no rows for an unknown userId`() {
        assertEquals(0, userRepository.restoreByUserId("no-such-user"))
    }
}
