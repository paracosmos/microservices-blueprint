package com.matoo.auth.application.service

import com.matoo.auth.application.model.OAuthRequestModel
import com.matoo.auth.application.port.`in`.AuthUseCase
import com.matoo.auth.application.port.out.MemberPort
import com.matoo.auth.application.port.out.OAuthClientPort
import com.matoo.auth.application.port.out.RefreshTokenPort
import com.matoo.auth.application.port.out.SignInThrottlePort
import com.matoo.auth.application.port.out.TokenProviderPort
import com.matoo.auth.domain.model.Member
import com.matoo.auth.domain.model.RotateResult
import com.matoo.auth.domain.model.SessionTokens
import com.matoo.auth.domain.service.AuthDomainService
import com.matoo.auth.domain.service.PkceVerifier
import com.matoo.core.constant.EmailType
import com.matoo.core.dto.user.OAuthSigninRequest
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.TooManyRequestsException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * Sign-in, refresh and sign-out. The same rules as the Rust auth module: one 401 for an unknown
 * email and a wrong password, a per-email attempt limit, refresh tokens rotated on every use, and
 * the member read again on refresh so a withdrawal or role change takes effect.
 */
@Service
class AuthApplicationService(
    private val authDomainService: AuthDomainService,
    private val tokenProviderPort: TokenProviderPort,
    private val memberPort: MemberPort,
    private val oauthClientPort: OAuthClientPort,
    private val refreshTokenPort: RefreshTokenPort,
    private val signInThrottlePort: SignInThrottlePort,
) : AuthUseCase {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override suspend fun signIn(
        email: String,
        password: String,
    ): SessionTokens {
        signInThrottlePort.attempt(email)?.let { wait ->
            logger.info("sign-in refused: too many attempts for this email")
            throw TooManyRequestsException(wait, "too many failed sign-ins, try again later")
        }
        val member = memberPort.verify(email, password) ?: throw DomainException(ErrorCode.UNAUTHORIZED)
        signInThrottlePort.reset(email)
        return start(member)
    }

    override suspend fun refresh(refreshToken: String): SessionTokens {
        val rotated =
            when (val result = refreshTokenPort.rotate(refreshToken)) {
                is RotateResult.Rotated -> {
                    result
                }

                RotateResult.Invalid -> {
                    throw DomainException(ErrorCode.UNAUTHORIZED)
                }

                RotateResult.Reused -> {
                    logger.warn("refresh token reused, session revoked")
                    throw DomainException(ErrorCode.UNAUTHORIZED)
                }
            }
        val member = memberPort.active(rotated.memberId)
        if (member == null) {
            refreshTokenPort.revoke(rotated.refresh.token)
            throw DomainException(ErrorCode.UNAUTHORIZED)
        }
        return SessionTokens(tokenProviderPort.issue(member), rotated.refresh)
    }

    override suspend fun signOut(refreshToken: String) {
        refreshTokenPort.revoke(refreshToken)
    }

    override suspend fun oauth(model: OAuthRequestModel): SessionTokens {
        if (!PkceVerifier.isValid(model.codeVerifier)) {
            throw DomainException(ErrorCode.BAD_REQUEST, "codeVerifier must be 43 to 128 unreserved characters (RFC 7636)")
        }
        val info = oauthClientPort.getExternalUserInfo(model.code, model.codeVerifier, model.provider)
        val member =
            memberPort.signinOAuth(
                OAuthSigninRequest(
                    oauthProvider = model.provider,
                    email = EmailType.of(info.email),
                    providerUid = info.id,
                    providerName = info.name ?: model.name,
                    providerPicture = info.picture,
                ),
            )
        return start(member)
    }

    private suspend fun start(member: Member): SessionTokens {
        authDomainService.validateUser(member.id)
        val refresh = refreshTokenPort.issue(member.id)
        logger.info("signed in")
        return SessionTokens(tokenProviderPort.issue(member), refresh)
    }
}
