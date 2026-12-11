package com.matoo.board.adapter.`in`.event

import com.matoo.board.application.model.Page
import com.matoo.board.application.model.PostView
import com.matoo.board.application.port.`in`.PostSearchUseCase
import com.matoo.core.event.EventSerde
import com.matoo.core.event.RejectedEventException
import com.matoo.core.event.dto.BoardEventTopic
import com.matoo.core.event.dto.PostChangedEvent
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.assertThrows
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PostChangedHandlerTest {
    private class Recorder : PostSearchUseCase {
        val indexed = mutableListOf<String>()

        override suspend fun search(
            text: String,
            page: Int,
            size: Int,
        ): Page<PostView> = Page(emptyList(), page, size, 0)

        override suspend fun indexPost(postId: String) {
            indexed += postId
        }

        override suspend fun rebuild() = 0L
    }

    private fun json(
        source: String,
        postId: String,
    ) = EventSerde.serialize(EventSerde.toEnvelope(BoardEventTopic.POST_CHANGED, source, PostChangedEvent(postId)))

    @Test
    fun `a post event from board indexes that post`() =
        runBlocking {
            val recorder = Recorder()
            assertTrue(PostChangedHandler(recorder).handleJson(json(PostChangedEvent.SOURCE, "p-1")))
            assertEquals(listOf("p-1"), recorder.indexed)
        }

    @Test
    fun `a malformed event, another source or a blank id is rejected`() {
        val recorder = Recorder()
        val handler = PostChangedHandler(recorder)
        for (bad in listOf("{", json("user", "p-1"), json(PostChangedEvent.SOURCE, " "))) {
            assertThrows<RejectedEventException> { runBlocking { handler.handleJson(bad) } }
        }
        assertTrue(recorder.indexed.isEmpty())
    }
}
