package com.matoo.user.adapter.out.session

import com.matoo.auth.application.port.out.RefreshTokenPort
import com.matoo.core.constant.IdType
import com.matoo.user.application.port.out.SessionPort
import org.springframework.stereotype.Component

@Component
class AuthSessionAdapter(
    private val refreshTokenPort: RefreshTokenPort,
) : SessionPort {
    override suspend fun endAll(memberId: IdType) = refreshTokenPort.revokeMember(memberId)
}
