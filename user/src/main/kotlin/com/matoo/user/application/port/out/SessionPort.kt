package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType

/**
 * The member's sign-in sessions and access tokens: what withdrawal, restore, recovery,
 * password reset and an administrator's change act on.
 * Each throws when its store cannot answer.
 */
interface SessionPort {
    /** Ends every refresh session of [memberId]. */
    suspend fun endAll(memberId: IdType)

    /** Makes board refuse the member's unexpired access tokens. */
    suspend fun revokeAccess(memberId: IdType)

    /** Undoes [revokeAccess]. */
    suspend fun reinstateAccess(memberId: IdType)

    /** Makes the auth module refuse new sign-in methods until the access tokens issued so far have expired. */
    suspend fun holdNewSignInMethods(memberId: IdType)

    /** Forgets the failed sign-ins of [email]. */
    suspend fun resetSignInFailures(email: String)

    /** Takes the lock that serializes the member's account changes; null while another request holds it. */
    suspend fun lock(memberId: IdType): String?

    /** Releases a lock taken with [lock]; [token] is what [lock] returned. */
    suspend fun unlock(
        memberId: IdType,
        token: String,
    )
}
