package com.matoo.board.contracts

/** Where board's events come from; consumers check [SOURCE]. */
object BoardEvents {
    /** The envelope source of every board event. */
    const val SOURCE = "board"

    /** Every event board publishes; consumers pick by event type. */
    const val STREAM = "board.events"
}
