package com.matoo.board.application.port.out

import com.matoo.board.application.model.AuthorSnapshot

/** board's copy of the members' public profiles, kept from user's member events; the query side reads it through [PostReadPort]. */
fun interface AuthorProfilePort {
    /** Stores [snapshot] unless a copy of the same or a newer version is there; true when stored. */
    fun apply(snapshot: AuthorSnapshot): Boolean
}
