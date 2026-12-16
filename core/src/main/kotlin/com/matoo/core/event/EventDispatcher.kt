package com.matoo.core.event

import com.matoo.core.event.EventSerde
import com.matoo.core.event.RejectedEventException
import com.matoo.core.event.TopicHandler
import com.matoo.core.event.dto.EventStreams

/** Routes an event to the handler of its type; types without one are not for this service. */
class EventDispatcher(
    handlers: List<TopicHandler>,
) {
    private val byType = handlers.associateBy { it.topic }

    /** True to acknowledge; throws [RejectedEventException] for an entry that is not an event. */
    suspend fun dispatch(fields: Map<String, String>): Boolean {
        val json = fields[EventStreams.FIELD] ?: throw RejectedEventException("missing ${EventStreams.FIELD} field")
        val type = EventSerde.eventType(json) ?: throw RejectedEventException("no eventType")
        val handler = byType[type] ?: return true
        return handler.handleJson(json)
    }
}
