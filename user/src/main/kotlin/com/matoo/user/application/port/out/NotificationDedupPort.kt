package com.matoo.user.application.port.out

/** Remembers which notifications went out, so an event delivered twice notifies once. */
fun interface NotificationDedupPort {
    /** True the first time [key] is claimed within the dedup window. */
    suspend fun claim(key: String): Boolean
}
