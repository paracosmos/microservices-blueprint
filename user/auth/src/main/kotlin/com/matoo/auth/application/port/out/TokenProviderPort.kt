package com.matoo.auth.application.port.out

import com.matoo.auth.domain.model.IssuedToken
import com.matoo.auth.domain.model.Member

/** Signs access tokens. */
fun interface TokenProviderPort {
    fun issue(member: Member): IssuedToken
}
