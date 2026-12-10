package com.matoo.core.support.auth

import com.matoo.core.constant.Roles
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import org.slf4j.LoggerFactory

/** Admin check for controllers behind the edge, which sets X-User-Id and X-User-Role from the token. */
object AdminGuard {
    private val log = LoggerFactory.getLogger(AdminGuard::class.java)

    /** Returns the admin's id: 401 without a user, 403 unless the role is admin (checked before any lookup). */
    fun requireAdmin(
        userId: String?,
        role: String?,
    ): String {
        val id = userId?.takeIf { it.isNotBlank() } ?: throw DomainException(ErrorCode.UNAUTHORIZED, "Sign in required")
        if (role != Roles.ADMIN) {
            log.warn("admin route refused: user_id={}", id)
            throw DomainException(ErrorCode.FORBIDDEN, "Admins only")
        }
        return id
    }
}
