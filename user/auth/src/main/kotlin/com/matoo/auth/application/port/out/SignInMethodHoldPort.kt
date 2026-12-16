package com.matoo.auth.application.port.out

/** The hold that keeps new sign-in methods off an account whose password was just reset. */
fun interface SignInMethodHoldPort {
    /** Seconds left of the member's hold; null when there is none. */
    suspend fun remainingSecs(memberId: String): Long?
}
