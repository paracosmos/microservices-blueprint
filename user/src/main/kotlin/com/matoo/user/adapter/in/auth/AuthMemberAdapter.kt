package com.matoo.user.adapter.`in`.auth

import com.matoo.auth.application.port.out.UserClientPort
import com.matoo.core.dto.user.LocalSigninRequest
import com.matoo.core.dto.user.OAuthSigninRequest
import com.matoo.core.dto.user.SigninResponse
import com.matoo.user.application.model.LocalSigninCommand
import com.matoo.user.application.model.toCommand
import com.matoo.user.application.model.toResponse
import com.matoo.user.application.port.`in`.UserUseCase
import org.springframework.stereotype.Component

/**
 * Serves the auth module's member lookup in-process. Auth used to reach this
 * through an internal HTTP endpoint; now that auth runs inside the user
 * service, the call goes straight to the use case.
 */
@Component
class AuthMemberAdapter(
    private val userUseCase: UserUseCase,
) : UserClientPort {
    override suspend fun signinLocal(body: LocalSigninRequest): SigninResponse =
        userUseCase
            .signinLocal(LocalSigninCommand(email = body.email.value, password = body.password.value))
            .toResponse()

    override suspend fun signinOAuth(body: OAuthSigninRequest): SigninResponse = userUseCase.signinOAuth(body.toCommand()).toResponse()
}
