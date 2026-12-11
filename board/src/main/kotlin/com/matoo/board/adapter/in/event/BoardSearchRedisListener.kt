package com.matoo.board.adapter.`in`.event

import com.matoo.board.adapter.`in`.cli.Command
import com.matoo.board.application.port.`in`.PostSearchUseCase
import com.matoo.board.infrastructure.search.SearchProperties
import com.matoo.core.event.EventDispatcher
import com.matoo.core.event.EventsProperties
import com.matoo.core.event.dto.EventDto
import com.matoo.core.event.dto.EventStreams
import com.matoo.core.event.redis.AbstractRedisEventListener
import org.springframework.data.redis.connection.stream.MapRecord
import org.springframework.data.redis.core.ReactiveRedisTemplate
import org.springframework.data.redis.stream.StreamReceiver
import org.springframework.stereotype.Component

/** The search indexer on board.events with `events.provider: redis` and search on; idle otherwise. */
@Component
class BoardSearchRedisListener(
    streamReceiver: StreamReceiver<String, MapRecord<String, String, String>>,
    redisTemplate: ReactiveRedisTemplate<String, String>,
    searchUseCase: PostSearchUseCase,
    events: EventsProperties,
    search: SearchProperties,
) : AbstractRedisEventListener<EventDto>(streamReceiver, redisTemplate) {
    companion object {
        /** The indexer's consumer group, shared by every board instance. */
        const val GROUP = "board-search"
    }

    private val dispatcher = EventDispatcher(listOf(PostChangedHandler(searchUseCase)))

    override val streamKeys: List<String> = listOf(EventStreams.BOARD_EVENTS)
    override val group: String = GROUP
    override val enabled: Boolean = search.enabled && events.provider == EventsProperties.REDIS && Command.current() == null

    override suspend fun handleMessage(
        streamKey: String,
        fields: Map<String, String>,
    ): Boolean = dispatcher.dispatch(fields)
}
