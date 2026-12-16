package com.matoo.user.domain.model.user

/** Outcome of linking a provider identity to a member. */
enum class LinkOutcome {
    /** Linked now, or already linked to this member. */
    LINKED,

    /** The identity belongs to another member. */
    TAKEN_BY_OTHER,

    /** The member has another identity of the same provider. */
    PROVIDER_IN_USE,

    NOT_FOUND,
}

/** Outcome of unlinking a provider identity. */
enum class UnlinkOutcome {
    REMOVED,
    NOT_LINKED,

    /** It is the member's only way to sign in (no password, no other provider). */
    LAST_METHOD,
    NOT_FOUND,
}
