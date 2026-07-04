package com.matoo.user.adapter.out.persistence.user

import com.matoo.core.constant.IdType
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

interface UserJpaRepository : JpaRepository<UserEntity, IdType> {

    @EntityGraph(attributePaths = ["providers"])
    fun findByEmail(email: String): UserEntity?

    @EntityGraph(attributePaths = ["providers"])
    fun findByUserId(userId: String): UserEntity?

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        """
        update UserEntity u
           set u.deletedAt = :now
         where u.userId = :id
           and u.deletedAt is null
        """
    )
    fun softDeleteById(
        @Param("id") id: IdType,
        @Param("now") now: Instant = Instant.now()
    ): Int

    @Query(
        value = """
           select exists(
            select 1
            from users
            where email = :email
        )
    """,
        nativeQuery = true
    )
    fun existsByEmail(@Param("email") email: String): Boolean

    // 복구 대상은 호출자 본인(userId) 계정으로 한정한다. deleted_at 조건이 있는 @SQLRestriction 을
    // 우회해 soft-delete 된 행을 되살려야 하므로 native query 를 사용한다.
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value = """
        update users
           set deleted_at = null
         where user_id = :userId
           and deleted_at is not null
        """,
        nativeQuery = true
    )
    fun restoreByUserId(
        @Param("userId") userId: IdType
    ): Int

}
