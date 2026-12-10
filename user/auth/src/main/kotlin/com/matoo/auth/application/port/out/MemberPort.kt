package com.matoo.auth.application.port.out

import com.matoo.auth.domain.model.Member
import com.matoo.core.dto.user.OAuthSigninRequest

/** The member store auth signs in against; served in-process by the user module. */
interface MemberPort {
    /** The member for these credentials, or null for an unknown email or a wrong password alike. */
    suspend fun verify(
        email: String,
        password: String,
    ): Member?

    suspend fun signinOAuth(body: OAuthSigninRequest): Member

    /** The member if it still exists and is not withdrawn. */
    suspend fun active(memberId: String): Member?
}
