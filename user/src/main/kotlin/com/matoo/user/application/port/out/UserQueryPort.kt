package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType
import com.matoo.core.port.QueryPort
import com.matoo.user.domain.model.user.User

interface UserQueryPort : QueryPort<User> {
    fun findByEmail(email: String): User?

    fun existsByEmail(email: String): Boolean

    fun restoreByUserId(userId: IdType): Int

    // 탈퇴(soft-delete) 계정의 userId 조회. 활성 계정/미존재면 null.
    fun findDeletedUserIdByEmail(email: String): IdType?
}
