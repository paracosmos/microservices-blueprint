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
        data: T,
    ): EventEnvelope<T> =
        EventEnvelope(
            type = topic.value,
            data = data,
        )

    fun <T : EventDto> serializeEnvelope(
        topic: EventTopic,
        data: T,
    ): String = serialize(value = toEnvelope(topic, data))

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
