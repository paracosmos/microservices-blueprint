package com.matoo.core.event

import com.matoo.core.event.dto.EventDto
import com.matoo.core.event.dto.EventEnvelope
import com.matoo.core.event.dto.EventTopic
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.JavaType
import tools.jackson.module.kotlin.jacksonObjectMapper

object EventSerde {
    private val mapper = jacksonObjectMapper()

    private val mapType = object : TypeReference<Map<String, String?>>() {}

    fun toStringMap(message: EventDto): Map<String, String?> = mapper.convertValue(message, mapType)

    fun serialize(value: Any): String = mapper.writeValueAsString(value)

    fun <T : Any> deserialize(
        json: String,
        type: Class<T>,
    ): T = mapper.readValue(json, type)

    fun <T : Any> deserialize(
        json: String,
        type: JavaType,
    ): T = mapper.readValue(json, type)

    fun <T : EventDto> toEnvelope(
        topic: EventTopic,
        source: String,
        payload: T,
    ): EventEnvelope<T> =
        EventEnvelope(
            eventType = topic.value,
            source = source,
            payload = payload,
        )

    fun <T : EventDto> serializeEnvelope(
        topic: EventTopic,
        source: String,
        payload: T,
    ): String = serialize(value = toEnvelope(topic, source, payload))

    /** The event type of an envelope, or null when the JSON is not one. */
    fun eventType(json: String): String? = runCatching { mapper.readTree(json).get("eventType")?.asString() }.getOrNull()

    /** The event id of an envelope, or null when the JSON is not one. */
    fun eventId(json: String): String? = runCatching { mapper.readTree(json).get("eventId")?.asString() }.getOrNull()

    fun <T : EventDto> deserializeEnvelope(
        json: String,
        dataType: Class<T>,
    ): EventEnvelope<T> {
        val javaType =
            mapper.typeFactory
                .constructParametricType(EventEnvelope::class.java, dataType)
        return deserialize(json, javaType)
    }
}
