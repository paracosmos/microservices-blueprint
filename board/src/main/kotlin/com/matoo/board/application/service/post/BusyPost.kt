package com.matoo.board.application.service.post

import com.matoo.board.application.port.out.PostBusyException
import com.matoo.core.support.exception.ServiceUnavailableException

const val MAX_POST_ID = 36

/** Seconds a client waits before retrying a write refused because its post was busy. */
const val RETRY_AFTER_SECS = 1L

/** Answers a busy post with SERVICE_UNAVAILABLE and Retry-After. */
internal suspend fun refusingBusy(block: suspend () -> Unit) =
    try {
        block()
    } catch (e: PostBusyException) {
        throw ServiceUnavailableException(RETRY_AFTER_SECS, e.message, e)
    }
