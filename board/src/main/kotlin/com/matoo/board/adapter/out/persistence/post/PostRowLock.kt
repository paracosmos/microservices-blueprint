package com.matoo.board.adapter.out.persistence.post

import java.sql.SQLException

/** Longest wait for a post row's lock in a member's like or report. */
const val LOCK_TIMEOUT_MS = 500

/** Bounds the wait for row locks to the rest of the transaction. */
const val LIMIT_LOCK_WAIT = "set local lock_timeout = '${LOCK_TIMEOUT_MS}ms'"

private const val LOCK_NOT_AVAILABLE = "55P03"

/** Whether [LIMIT_LOCK_WAIT] ended the statement. */
internal fun lockTimedOut(e: Throwable): Boolean = sqlState(e) == LOCK_NOT_AVAILABLE

internal fun sqlState(e: Throwable): String? = generateSequence(e) { it.cause }.filterIsInstance<SQLException>().firstOrNull()?.sqlState
