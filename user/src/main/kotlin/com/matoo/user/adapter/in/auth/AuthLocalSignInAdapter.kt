package com.matoo.user.adapter.`in`.auth

import com.matoo.auth.application.port.out.LocalSignInPort
import com.matoo.user.application.port.`in`.LocalLinkUseCase
import org.springframework.stereotype.Component

/** Serves the auth module's local sign-in link in-process, straight from the user use case. */
@Component
class AuthLocalSignInAdapter(
    private val localLinkUseCase: LocalLinkUseCase,
) : LocalSignInPort {
    override suspend fun sendCode(memberId: String) = localLinkUseCase.sendCode(memberId)

    override suspend fun checkCode(
        memberId: String,
        code: String,
    ) = localLinkUseCase.checkCode(memberId, code)

    override suspend fun hash(password: String): String = localLinkUseCase.hash(password)

    override suspend fun link(
        memberId: String,
        code: String,
        hash: String,
    ) = localLinkUseCase.link(memberId, code, hash)
}
