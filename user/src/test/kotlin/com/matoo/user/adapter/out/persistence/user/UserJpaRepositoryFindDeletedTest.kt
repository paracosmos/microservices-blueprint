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
import kotlin.test.assertNull

/**
 * Checks the native query behaviour of findDeletedUserIdByEmail on H2 (plan section 2.4).
 *
 * Because of @SQLRestriction("deleted_at IS NULL"), regular finders do not see withdrawn rows. The recovery flow
 * must target withdrawn accounts only, so this checks that the native SELECT returns only rows with deleted_at IS NOT NULL
 * and returns null for active or missing emails (-> nothing sent -> no account enumeration leak).
 *
 * The database setup reuses the shared `test` profile (application-test.yml).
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
        name = "member",
        password = "enc:pw",
        createdAt = Instant.now(),
    )

    @Test
    fun `findDeletedUserIdByEmail returns the userId for a soft-deleted account`() {
        userRepository.save(newUser("user-deleted", "gone@example.com"))
        userRepository.softDeleteById("user-deleted")
        // Regular finders cannot see it (precondition).
        assertNull(userRepository.findByUserId("user-deleted"))

        assertEquals("user-deleted", userRepository.findDeletedUserIdByEmail("gone@example.com", Instant.EPOCH))
    }

    @Test
    fun `findDeletedUserIdByEmail returns null for an active account`() {
        userRepository.save(newUser("user-active", "active@example.com"))

        // An active account is not a recovery target -> null (nothing sent -> no enumeration leak).
        assertNull(userRepository.findDeletedUserIdByEmail("active@example.com", Instant.EPOCH))
    }

    @Test
    fun `findDeletedUserIdByEmail returns null for an unknown email`() {
        assertNull(userRepository.findDeletedUserIdByEmail("nobody@example.com", Instant.EPOCH))
    }

    @Test
    fun `findDeletedUserIdByEmail returns null after the account is restored`() {
        userRepository.save(newUser("user-x", "x@example.com"))
        userRepository.softDeleteById("user-x")
        assertEquals("user-x", userRepository.findDeletedUserIdByEmail("x@example.com", Instant.EPOCH))

        // After restore it is active again and drops out of the recovery targets.
        assertEquals(1, userRepository.restoreWithdrawn("user-x", Instant.EPOCH))
        assertNull(userRepository.findDeletedUserIdByEmail("x@example.com", Instant.EPOCH))
    }
}
