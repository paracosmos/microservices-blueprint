package com.matoo.user.contracts

/** Where user's events come from; consumers check [SOURCE]. */
object UserEvents {
    /** The envelope source of every user event. */
    const val SOURCE = "user"

    /** Every event user publishes; consumers pick by event type. */
    const val STREAM = "user.events"
}
