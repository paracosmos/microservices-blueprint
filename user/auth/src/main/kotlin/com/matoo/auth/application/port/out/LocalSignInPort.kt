package com.matoo.auth.application.port.out

/**
 * Links an email and password sign-in to an active member who has none, with a code mailed to the account address.
 * Served in-process by the user module. Each step is separate so a step-up code can be asked for between them.
 * A step fails with 401 when not an active, unsuspended member, and 409 when the member has a password already.
 */
interface LocalSignInPort {
    /** Mails a code to the member's address: 429 with Retry-After while the last one is recent, 503 when the mail fails. */
    suspend fun sendCode(memberId: String)

    /** Counts one check of [code]: 400 when it is wrong, expired or used up. */
    suspend fun checkCode(
        memberId: String,
        code: String,
    )

    /** The hash to store for [password]. */
    suspend fun hash(password: String): String

    /** Spends [code], stores [hash] as the member's first password and mails the notice: 400 for a code no longer live. */
    suspend fun link(
        memberId: String,
        code: String,
        hash: String,
    )
}
