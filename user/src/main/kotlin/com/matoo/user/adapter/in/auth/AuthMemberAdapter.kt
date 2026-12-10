package com.matoo.user.adapter.`in`.auth

import com.matoo.auth.application.port.out.MemberPort
import com.matoo.auth.domain.model.Member
import com.matoo.core.dto.user.OAuthSigninRequest
import com.matoo.user.application.model.LocalSigninCommand
import com.matoo.user.application.model.SigninQuery
import com.matoo.user.application.model.toCommand
import com.matoo.user.application.port.`in`.UserUseCase
import org.springframework.stereotype.Component

/** Serves the auth module's member lookups in-process, straight from the user use case. */
@Component
class AuthMemberAdapter(
    private val userUseCase: UserUseCase,
) : MemberPort {
    override suspend fun verify(
        email: String,
        password: String,
    ): Member? = userUseCase.signinLocal(LocalSigninCommand(email = email, password = password))?.toMember()

    override suspend fun signinOAuth(body: OAuthSigninRequest): Member = userUseCase.signinOAuth(body.toCommand()).toMember()

    override suspend fun active(memberId: String): Member? = userUseCase.findActive(memberId)?.toMember()

    private fun SigninQuery.toMember() = Member(id = userId, role = role)
}
