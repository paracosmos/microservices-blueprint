package com.matoo.board.application.port.out

import com.matoo.board.application.model.AuthorSnapshot

/** board's copy of the members' public profiles (read model), kept from user's member events. */
interface AuthorProfilePort {
    /** Stores [snapshot] unless a copy of the same or a newer version is there; true when stored. */
    fun apply(snapshot: AuthorSnapshot): Boolean

    /** The nicknames of the active members among [userIds]; others are left out. */
    fun nicknames(userIds: Collection<String>): Map<String, String>
}
