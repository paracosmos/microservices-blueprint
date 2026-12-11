package com.matoo.user.adapter.`in`.event.redis

import com.matoo.core.event.dto.EventStreams
import com.matoo.core.event.dto.UserEventDto
import com.matoo.user.adapter.`in`.event.UserEventDispatcher
import com.matoo.user.infrastructure.config.event.UserEventsProperties
import com.matoo.user.infrastructure.config.redis.AbstractRedisEventListener
import org.springframework.data.redis.connection.stream.MapRecord
import org.springframework.data.redis.core.ReactiveRedisTemplate
import org.springframework.data.redis.stream.StreamReceiver
import org.springframework.stereotype.Component

/** The consumer with `events.provider: redis`; idle otherwise. */
@Component
class UserRedisRedisEventListener(
    streamReceiver: StreamReceiver<String, MapRecord<String, String, String>>,
    redisTemplate: ReactiveRedisTemplate<String, String>,
    private val userEventDispatcher: UserEventDispatcher,
    properties: UserEventsProperties,
) : AbstractRedisEventListener<UserEventDto>(streamReceiver, redisTemplate) {
    companion object {
        /** The consumer group, shared by every user instance. */
        const val GROUP = "user-service"
    }

    override val streamKeys: List<String> = listOf(EventStreams.BOARD_EVENTS)
    override val group: String = GROUP
    override val enabled: Boolean = properties.provider == UserEventsProperties.REDIS

    override suspend fun handleMessage(
        streamKey: String,
        fields: Map<String, String>,
    ): Boolean = userEventDispatcher.dispatch(fields)
}
