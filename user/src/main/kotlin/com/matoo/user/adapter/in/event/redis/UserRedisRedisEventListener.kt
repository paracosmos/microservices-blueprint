package com.matoo.user.adapter.`in`.event.redis

import com.matoo.core.event.EventDispatcher
import com.matoo.core.event.EventsProperties
import com.matoo.core.event.dto.EventStreams
import com.matoo.core.event.dto.UserEventDto
import com.matoo.core.event.redis.AbstractRedisEventListener
import com.matoo.user.adapter.`in`.cli.Command
import org.springframework.data.redis.core.ReactiveRedisTemplate
import org.springframework.stereotype.Component

/** The consumer with `events.provider: redis`; idle otherwise. */
@Component
class UserRedisRedisEventListener(
    redisTemplate: ReactiveRedisTemplate<String, String>,
    private val eventDispatcher: EventDispatcher,
    properties: EventsProperties,
) : AbstractRedisEventListener<UserEventDto>(redisTemplate) {
    companion object {
        /** The consumer group, shared by every user instance. */
        const val GROUP = "user-service"
    }

    override val streamKeys: List<String> = listOf(EventStreams.BOARD_EVENTS)
    override val group: String = GROUP

    // A one-shot command must not take stream entries it would leave pending.
    override val enabled: Boolean = properties.provider == EventsProperties.REDIS && Command.current() == null

    override suspend fun handleMessage(
        streamKey: String,
        fields: Map<String, String>,
    ): Boolean = eventDispatcher.dispatch(fields)
}
