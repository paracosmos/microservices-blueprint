package com.matoo.user.application.port.`in`

import com.matoo.core.constant.IdType

/**
 * Gives an active, unsuspended member without a password one, after a code mailed to the account address.
 * Every step is 401 for anyone else and 409 once the member has a password.
 */
interface LocalLinkUseCase {
    /** Mails a code: 429 with Retry-After while the last one is recent or used up, 503 when the mail fails (the code is dropped). */
    suspend fun sendCode(userId: IdType)

    /** Counts one check of [code]: 400 when it is wrong, expired or used up. */
    suspend fun checkCode(
        userId: IdType,
        code: String,
    )

    /** The hash to store for [password]. */
    suspend fun hash(password: String): String

    /** Spends [code], then stores [hash] with the `local` identity and a verified email, and mails the notice. */
    suspend fun link(
        userId: IdType,
        code: String,
        hash: String,
    )
}
