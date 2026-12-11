package com.matoo.board.application.port.`in`

import com.matoo.board.application.model.AuthorSnapshot

/** Author nicknames from board's own copy, so posts and comments need no call to user. */
interface AuthorUseCase {
    /**
     * Stores a member snapshot; false when it was older than the copy. Throws IllegalArgumentException
     * for a snapshot that can never be stored (an active member without a nickname, and so on).
     */
    suspend fun apply(snapshot: AuthorSnapshot): Boolean

    /** The current nicknames of the active members among [userIds]. */
    suspend fun nicknames(userIds: Collection<String>): Map<String, String>
}
