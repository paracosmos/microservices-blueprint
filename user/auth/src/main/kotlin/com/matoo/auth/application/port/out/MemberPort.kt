package com.matoo.auth.application.port.out

import com.matoo.auth.domain.model.Member
import com.matoo.core.dto.OAuthProvider
import com.matoo.core.dto.user.OAuthSigninRequest

/** The member store auth signs in against; served in-process by the user module. */
interface MemberPort {
    /** The member for these credentials, or null for an unknown email or a wrong password alike. */
    suspend fun verify(
        email: String,
        password: String,
    ): Member?

    /**
     * The member linked to the identity; else the verified account with the same email (linked now);
     * else a link request for an account whose email was never verified; else a new member.
     */
    suspend fun signinOAuth(body: OAuthSigninRequest): ExternalSignIn

    /** Links an identity the member has just proven at the provider. */
    suspend fun linkOAuth(
        memberId: String,
        body: OAuthSigninRequest,
    ): LinkResult

    /** How the member signs in; null when not an active member. */
    suspend fun signInMethods(memberId: String): SignInMethods?

    /** Unlinks the member's identity of [provider], never the last way to sign in. */
    suspend fun unlinkOAuth(
        memberId: String,
        provider: OAuthProvider,
    ): LinkResult

    /** The member if it still exists and is not withdrawn. */
    suspend fun active(memberId: String): Member?

    /** The active member's second-factor state; null when not an active member. */
    suspend fun mfaAccount(memberId: String): MfaAccount?

    /** Stores or clears (null) the sealed TOTP secret; false when not an active member. */
    suspend fun setTotpSecret(
        memberId: String,
        sealed: String?,
    ): Boolean

    /** Replaces the password of a member who has one, after checking [current]. */
    suspend fun changePassword(
        memberId: String,
        current: String,
        new: String,
    ): PasswordChangeResult
}

/** Outcome of a provider sign-in. */
sealed interface ExternalSignIn {
    data class SignedIn(
        val member: Member,
    ) : ExternalSignIn

    /** An account whose email is not verified holds the provider's email; its owner signs in to link. */
    data class LinkRequired(
        val memberId: String,
    ) : ExternalSignIn
}

/** Outcome of linking or unlinking a provider. */
enum class LinkResult {
    DONE,
    TAKEN_BY_OTHER,
    PROVIDER_IN_USE,
    NOT_LINKED,
    LAST_METHOD,
    NOT_FOUND,
}

/** How a member signs in: a password, and linked providers in lower case ("github", "google"). */
data class SignInMethods(
    val password: Boolean,
    val providers: List<String>,
    /** Whether the server offers TOTP. */
    val totpAvailable: Boolean = false,
    /** Whether the member has TOTP on. */
    val totpEnabled: Boolean = false,
)

enum class PasswordChangeResult {
    CHANGED,
    WRONG_PASSWORD,

    /** The account signs in with OAuth only. */
    NO_PASSWORD,
    NOT_FOUND,
}
