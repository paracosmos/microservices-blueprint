package com.matoo.auth.application.port.out

import com.matoo.auth.application.model.OAuthSigninRequest
import com.matoo.auth.domain.model.Member
import com.matoo.auth.domain.model.OAuthProvider

/** The member store auth signs in against; served in-process by the user module. */
interface MemberPort {
    /**
     * The member for these credentials, or null for an unknown email or a wrong password alike.
     * FORBIDDEN for a suspended member with the right password.
     */
    suspend fun verify(
        email: String,
        password: String,
    ): Member?

    /** Whether [locale] can be given to [signinOAuth]; asked before the provider's single-use code is spent. */
    fun acceptsLocale(locale: String): Boolean

    /**
     * The member linked to the identity; else the verified account with the same email (linked now);
     * else a link request for an account whose email was never verified; else a new member.
     * FORBIDDEN for a suspended member.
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

    /** The member if it still exists and is neither withdrawn nor suspended. */
    suspend fun active(memberId: String): Member?

    /** The active member's second-factor state; null when not an active member. */
    suspend fun mfaAccount(memberId: String): MfaAccount?

    /**
     * Turns TOTP on: stores the sealed secret, records [step] as used and replaces the recovery codes with
     * [recoveryHashes], all at once. False when not an active member or TOTP is already on.
     */
    suspend fun enableTotp(
        memberId: String,
        totp: StoredTotp,
        step: Long,
        recoveryHashes: List<String>,
    ): Boolean

    /** Turns TOTP off and deletes the recovery codes; false when it is already off or not an active member. */
    suspend fun disableTotp(memberId: String): Boolean

    /** Records [step] as used, atomically, if it is later than the last used step (RFC 6238 section 5.2). */
    suspend fun spendTotpStep(
        memberId: String,
        step: Long,
    ): Boolean

    /** Spends the unused recovery code with this hash; false when there is none. */
    suspend fun spendRecoveryCode(
        memberId: String,
        hash: String,
    ): Boolean

    /** Replaces every recovery code; false when TOTP is off. */
    suspend fun replaceRecoveryCodes(
        memberId: String,
        hashes: List<String>,
    ): Boolean

    /** Checks [current] and changes nothing: null when it is the password, else why not. */
    suspend fun passwordMatches(
        memberId: String,
        current: String,
    ): PasswordChangeResult?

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
    val emailVerified: Boolean,
    val providers: List<String>,
    /** Whether the server offers TOTP. */
    val totpAvailable: Boolean = false,
    /** Whether the member has TOTP on. */
    val totpEnabled: Boolean = false,
    /** Unused recovery codes; 0 while TOTP is off. */
    val recoveryCodesLeft: Int = 0,
    /** The member holds the admin role, but tokens leave it out until TOTP is on. */
    val adminTotpRequired: Boolean = false,
)

enum class PasswordChangeResult {
    CHANGED,
    WRONG_PASSWORD,

    /** The account signs in with OAuth only. */
    NO_PASSWORD,
    NOT_FOUND,
}
