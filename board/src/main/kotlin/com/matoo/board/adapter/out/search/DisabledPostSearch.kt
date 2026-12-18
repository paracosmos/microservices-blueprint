package com.matoo.board.adapter.out.search

import com.matoo.board.application.model.PostView
import com.matoo.board.application.port.out.PostSearchPort
import com.matoo.board.application.port.out.SearchUnavailableException
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.SearchText

/** The search engine while search is off (APP__SEARCH__ENABLED=false): every call is unavailable. */
class DisabledPostSearch : PostSearchPort {
    private fun off(): Nothing = throw SearchUnavailableException("search is off", failure = false)

    override suspend fun upsert(posts: List<PostView>) = off()

    override suspend fun remove(ids: List<String>) = off()

    override suspend fun search(
        text: SearchText,
        page: PageQuery,
        createdAt: DateRange,
    ): Pair<List<String>, Long> = off()

    override suspend fun beginRebuild(): String = off()

    override suspend fun backfill(posts: List<PostView>) = off()

    override suspend fun finishRebuild(index: String) = off()

    override suspend fun abortRebuild(index: String) = off()
}
