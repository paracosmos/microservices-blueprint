package com.matoo.board.application.port.`in`

import com.matoo.board.application.model.AuthorSnapshot

/**
 * Keeps board's copy of the members' public profiles from user's member events (Event-Carried State
 * Transfer), so posts and comments need no call to user. The query side joins the copy into its views.
 */
fun interface AuthorUseCase {
    /**
     * Stores a member snapshot; false when it was older than the copy. Throws InvalidSnapshotException
     * for a snapshot that can never be stored (an active member without a nickname, and so on).
     * A purged member's likes are removed on every delivery of its snapshot.
     */
    suspend fun apply(snapshot: AuthorSnapshot): Boolean
}
