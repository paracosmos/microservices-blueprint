package com.matoo.auth.application.service

import com.matoo.auth.application.model.OAuthRequestModel
import com.matoo.auth.application.model.OAuthSigninRequest
import com.matoo.auth.application.port.`in`.AuthUseCase
import com.matoo.auth.application.port.out.ExternalSignIn
import com.matoo.auth.application.port.out.LinkResult
import com.matoo.auth.application.port.out.MemberPort
import com.matoo.auth.application.port.out.MfaStorePort
import com.matoo.auth.application.port.out.OAuthClientPort
import com.matoo.auth.application.port.out.PasswordChangeResult
import com.matoo.auth.application.port.out.PendingLink
import com.matoo.auth.application.port.out.PendingLinkPort
import com.matoo.auth.application.port.out.RefreshTokenPort
import com.matoo.auth.application.port.out.SignInMethods
import com.matoo.auth.application.port.out.SignInThrottlePort
import com.matoo.auth.application.port.out.ThrottleKey
import com.matoo.auth.application.port.out.TokenProviderPort
import com.matoo.auth.domain.model.IssuedToken
import com.matoo.auth.domain.model.Member
import com.matoo.auth.domain.model.OAuthOutcome
import com.matoo.auth.domain.model.OAuthProvider
import com.matoo.auth.domain.model.RotateResult
import com.matoo.auth.domain.model.SessionTokens
import com.matoo.auth.domain.model.SignInOutcome
import com.matoo.auth.domain.service.AuthDomainService
import com.matoo.auth.domain.service.PkceVerifier
import com.matoo.core.constant.EmailType
import com.matoo.core.constant.Roles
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
    private val pendingLinkPort: PendingLinkPort,
    private val mfaGuard: MfaGuard,
    private val mfaStorePort: MfaStorePort,
    private val signInMethodGuard: SignInMethodGuard,
) : AuthUseCase {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override suspend fun signIn(
        email: String,
        password: String,
        linkToken: String?,
    ): SignInOutcome {
        signInThrottlePort.attempt(ThrottleKey.SignIn(email))?.let { wait ->
            logger.info("sign-in refused: too many attempts for this email")
            throw TooManyRequestsException(wait, "too many failed sign-ins, try again later")
        }
        val member = memberPort.verify(email, password) ?: throw DomainException(ErrorCode.UNAUTHORIZED)
        signInThrottlePort.reset(ThrottleKey.SignIn(email))
        mfaGuard.challengeFor(member.id, linkToken)?.let { return SignInOutcome.MfaRequired(it) }
        val linked = linkToken?.let { linkPending(member, it) }
        return SignInOutcome.Tokens(start(member).copy(linkedProvider = linked))
    }

    override suspend fun verifyMfa(
        mfaToken: String,
        code: String,
    ): SessionTokens {
        if (!mfaGuard.enabled) throw DomainException(ErrorCode.NOT_FOUND)
        val challenge = mfaStorePort.challenge(mfaToken) ?: throw DomainException(ErrorCode.UNAUTHORIZED)
        val stored =
            memberPort.mfaAccount(challenge.memberId)?.totp ?: throw DomainException(ErrorCode.UNAUTHORIZED)
        if (!mfaGuard.check(challenge.memberId, stored, code)) throw MfaGuard.wrongCode(ErrorCode.UNAUTHORIZED)
        if (!mfaStorePort.endChallenge(mfaToken)) throw DomainException(ErrorCode.UNAUTHORIZED)
        val member = memberPort.active(challenge.memberId) ?: throw DomainException(ErrorCode.UNAUTHORIZED)
        val linked = challenge.linkToken?.let { linkPending(member, it) }
        return start(member).copy(linkedProvider = linked)
    }

    /**
     * Links the identity a provider sign-in left waiting for this member. A token of another member, an
     * expired one or a lost race links nothing; the sign-in itself still succeeds.
     */
    private suspend fun linkPending(
        member: Member,
        token: String,
    ): OAuthProvider? {
        val link = pendingLinkPort.take(token)
        if (link == null || link.memberId != member.id) {
            logger.info("link token unknown, expired or of another member")
            return null
        }
        val result =
            memberPort.linkOAuth(
                member.id,
                OAuthSigninRequest(
                    oauthProvider = link.provider,
                    email = EmailType.of(link.email),
                    providerUid = link.subject,
                    providerPicture = link.picture,
                ),
            )
        logger.info("provider {} at sign-in: {}", link.provider, result)
        return link.provider.takeIf { result == LinkResult.DONE }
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
        return SessionTokens(access(member), rotated.refresh)
    }

    override suspend fun signOut(refreshToken: String) {
        refreshTokenPort.revoke(refreshToken)
    }

    override suspend fun oauth(model: OAuthRequestModel): OAuthOutcome {
        model.locale?.takeUnless(memberPort::acceptsLocale)?.let {
            throw DomainException(ErrorCode.BAD_REQUEST, "unknown locale \"$it\"")
        }
        val identity = identify(model).copy(locale = model.locale)
        return when (val outcome = memberPort.signinOAuth(identity)) {
            is ExternalSignIn.SignedIn -> {
                mfaGuard.challengeFor(outcome.member.id, null)?.let { OAuthOutcome.MfaRequired(it) }
                    ?: OAuthOutcome.Tokens(start(outcome.member))
            }

            is ExternalSignIn.LinkRequired -> {
                val token =
                    pendingLinkPort.save(
                        PendingLink(
                            outcome.memberId,
                            model.provider,
                            identity.providerUid,
                            identity.email.value,
                            identity.providerPicture,
                        ),
                    )
                logger.info("sign-in needed to link {}", model.provider)
                OAuthOutcome.LinkRequired(model.provider, token)
            }
        }
    }

    override suspend fun linkOAuth(
        memberId: String,
        model: OAuthRequestModel,
    ) {
        val identity = identify(model)
        // After the provider's answer, so a reset during the call is seen.
        signInMethodGuard.requireNoHold(memberId)
        linkProblem(memberPort.linkOAuth(memberId, identity))?.let { throw it }
        logger.info("provider {} linked", model.provider)
    }

    override suspend fun signInMethods(memberId: String): SignInMethods {
        val methods = memberPort.signInMethods(memberId) ?: throw DomainException(ErrorCode.UNAUTHORIZED)
        val account = if (mfaGuard.enabled) memberPort.mfaAccount(memberId)?.takeIf { it.totp != null } else null
        val adminTotpRequired = mfaGuard.enabled && account == null && memberPort.active(memberId)?.role == Roles.ADMIN
        return methods.copy(
            totpAvailable = mfaGuard.enabled,
            totpEnabled = account != null,
            recoveryCodesLeft = account?.recoveryCodesLeft ?: 0,
            adminTotpRequired = adminTotpRequired,
        )
    }

    override suspend fun unlinkOAuth(
        memberId: String,
        provider: OAuthProvider,
        code: String?,
    ) {
        mfaGuard.stepUp(memberId, code)
        linkProblem(memberPort.unlinkOAuth(memberId, provider))?.let { throw it }
        logger.info("provider {} unlinked", provider)
    }

    /** Exchanges the code and identifies the provider account; the email is the provider's verified one. */
    private suspend fun identify(model: OAuthRequestModel): OAuthSigninRequest {
        if (!PkceVerifier.isValid(model.codeVerifier)) {
            throw DomainException(ErrorCode.BAD_REQUEST, "codeVerifier must be 43 to 128 unreserved characters (RFC 7636)")
        }
        val info = oauthClientPort.getExternalUserInfo(model.code, model.codeVerifier, model.provider, model.redirectUri)
        return OAuthSigninRequest(
            oauthProvider = model.provider,
            email = EmailType.of(info.email),
            providerUid = info.id,
            providerName = info.name,
            providerPicture = info.picture,
        )
    }

    /** The error for a failed link or unlink; null when it was done. */
    private fun linkProblem(result: LinkResult): DomainException? =
        when (result) {
            LinkResult.DONE -> null
            LinkResult.TAKEN_BY_OTHER -> DomainException(ErrorCode.CONFLICT, "this provider account is linked to another member")
            LinkResult.PROVIDER_IN_USE -> DomainException(ErrorCode.CONFLICT, "another account of this provider is already linked")
            LinkResult.LAST_METHOD -> DomainException(ErrorCode.CONFLICT, "the last sign-in method cannot be removed")
            LinkResult.NOT_LINKED -> DomainException(ErrorCode.NOT_FOUND)
            LinkResult.NOT_FOUND -> DomainException(ErrorCode.UNAUTHORIZED)
        }

    override suspend fun changePassword(
        memberId: String,
        current: String,
        new: String,
        code: String?,
    ) {
        val key = ThrottleKey.PasswordChange(memberId)
        signInThrottlePort.attempt(key)?.let { wait ->
            throw TooManyRequestsException(wait, "too many failed attempts, try again later")
        }
        // The current password before the step-up, so a typo does not spend a recovery code.
        memberPort.passwordMatches(memberId, current)?.let { throw passwordProblem(it) }
        mfaGuard.stepUp(memberId, code)
        memberPort.changePassword(memberId, current, new).takeUnless { it == PasswordChangeResult.CHANGED }?.let {
            throw passwordProblem(it)
        }
        // The password is stored: ending the sessions comes first, and a failure is reported.
        // The port does not name its store's exceptions, so any runtime failure counts.
        @Suppress("TooGenericExceptionCaught")
        try {
            refreshTokenPort.revokeMember(memberId)
        } catch (e: RuntimeException) {
            logger.error("password changed but sessions not ended", e)
            throw DomainException(
                ErrorCode.SERVICE_UNAVAILABLE,
                "password changed; other sessions could not be ended, try again",
                e,
            )
        }
        runCatching { signInThrottlePort.reset(key) }.onFailure { logger.warn("password change counter not reset", it) }
        logger.info("password changed, sessions ended")
    }

    private fun passwordProblem(result: PasswordChangeResult): DomainException =
        when (result) {
            // 403, not 401: the access token is fine, so a client must not refresh or sign out.
            PasswordChangeResult.WRONG_PASSWORD -> {
                DomainException(ErrorCode.FORBIDDEN, "the current password is wrong", type = WRONG_PASSWORD_TYPE)
            }

            PasswordChangeResult.NO_PASSWORD -> {
                DomainException(ErrorCode.CONFLICT, "the account has no password")
            }

            PasswordChangeResult.NOT_FOUND, PasswordChangeResult.CHANGED -> {
                DomainException(ErrorCode.UNAUTHORIZED)
            }
        }

    private suspend fun start(member: Member): SessionTokens {
        authDomainService.validateUser(member.id)
        val refresh = refreshTokenPort.issue(member.id)
        logger.info("signed in")
        return SessionTokens(access(member), refresh)
    }

    /**
     * The access token. While MFA is enabled, an admin without TOTP gets no role (OWASP Multifactor Authentication
     * Cheat Sheet: MFA for administrative accounts); each refresh decides again.
     */
    private suspend fun access(member: Member): IssuedToken {
        val granted =
            if (member.role == Roles.ADMIN && mfaGuard.enabled && !mfaGuard.totpEnabled(member.id)) {
                logger.info("admin role left out of the token: TOTP is off")
                member.copy(role = null)
            } else {
                member
            }
        return tokenProviderPort.issue(granted)
    }

    companion object {
        /** Problem `type` of a wrong current password, told apart from a step-up 403. */
        const val WRONG_PASSWORD_TYPE = "urn:blueprint:problem:wrong-password"
    }
}
