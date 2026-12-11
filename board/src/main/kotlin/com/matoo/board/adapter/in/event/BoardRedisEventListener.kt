package com.matoo.board.adapter.`in`.event

import com.matoo.board.adapter.`in`.cli.Command
import com.matoo.core.event.EventDispatcher
import com.matoo.core.event.EventsProperties
import com.matoo.core.event.dto.EventDto
import com.matoo.core.event.dto.EventStreams
import com.matoo.core.event.redis.AbstractRedisEventListener
import org.springframework.data.redis.connection.stream.MapRecord
import org.springframework.data.redis.core.ReactiveRedisTemplate
import org.springframework.data.redis.stream.StreamReceiver
import org.springframework.stereotype.Component

/** The consumer of user events with `events.provider: redis`; idle otherwise. */
@Component
class BoardRedisEventListener(
    streamReceiver: StreamReceiver<String, MapRecord<String, String, String>>,
    redisTemplate: ReactiveRedisTemplate<String, String>,
    private val eventDispatcher: EventDispatcher,
    properties: EventsProperties,
) : AbstractRedisEventListener<EventDto>(streamReceiver, redisTemplate) {
    companion object {
        /** The consumer group, shared by every board instance. */
        const val GROUP = "board-service"
    }

    override val streamKeys: List<String> = listOf(EventStreams.USER_EVENTS)
    override val group: String = GROUP
    override val enabled: Boolean = properties.provider == EventsProperties.REDIS && Command.current() == null

    override suspend fun handleMessage(
        streamKey: String,
        fields: Map<String, String>,
    ): Boolean = eventDispatcher.dispatch(fields)
}
