package com.matoo.core.event

interface TopicHandler {
    /** The event type this handler accepts, matched against the envelope eventType. */
    val topic: String

    suspend fun handleJson(json: String): Boolean
}
