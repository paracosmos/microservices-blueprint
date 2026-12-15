package com.matoo.user.adapter.out.persistence.user

import com.matoo.core.constant.IdType
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository
import org.springframework.data.repository.query.Param
import java.time.Instant

/** Writes the sealed TOTP secret (users.totp_secret_enc); the auth module seals and opens it. */
interface UserTotpJpaRepository : Repository<UserEntity, IdType> {
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value = "update users set totp_secret_enc = :sealed, updated_at = :at where id = :userId and deleted_at is null",
        nativeQuery = true,
    )
    fun updateTotpSecret(
        @Param("userId") userId: String,
        @Param("sealed") sealed: String?,
        @Param("at") at: Instant,
    ): Int
}
