package com.matoo.user.adapter.out.persistence.user

import com.matoo.user.domain.model.user.AdminAccount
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The admin queries on H2 (shared `test` profile): withdrawn rows never count as admins. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class UserJpaRepositoryAdminTest {
    @TestConfiguration
    class ObjectMapperTestConfig {
        @Bean
        fun objectMapper(): ObjectMapper = ObjectMapper()
    }

    @Autowired
    lateinit var userRepository: UserJpaRepository

    private fun save(
        userId: String,
        email: String,
    ) = userRepository.save(UserEntity(userId = userId, email = email, name = "member", password = "enc:pw", createdAt = Instant.now()))

    @Test
    fun `grantAdmin promotes an active member only`() {
        assertEquals(0L, userRepository.countIncludingDeleted())
        save("u-a", "a@example.com")
        save("u-b", "b@example.com")
        userRepository.softDeleteById("u-b")

        assertEquals(0, userRepository.grantAdmin("u-b"))
        assertFalse(userRepository.existsByRoleAndSuspendedAtIsNull(AdminAccount.ROLE))
        assertEquals(1, userRepository.grantAdmin("u-a"))
        assertTrue(userRepository.existsByRoleAndSuspendedAtIsNull(AdminAccount.ROLE))
        assertEquals(2L, userRepository.countIncludingDeleted())
    }

    @Test
    fun `a withdrawn admin is not an admin`() {
        save("u-c", "c@example.com")
        userRepository.grantAdmin("u-c")
        userRepository.softDeleteById("u-c")
        assertFalse(userRepository.existsByRoleAndSuspendedAtIsNull(AdminAccount.ROLE))
        userRepository.restoreWithdrawn("u-c", Instant.EPOCH)
        assertFalse(userRepository.existsByRoleAndSuspendedAtIsNull(AdminAccount.ROLE), "a restored account must not come back as admin")
    }
}
