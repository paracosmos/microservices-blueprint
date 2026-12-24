package com.matoo.board.adapter.out.search

import com.matoo.board.application.model.PostView
import com.matoo.board.infrastructure.search.SearchConfig
import com.matoo.board.infrastructure.search.SearchProperties
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.SearchText
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.springframework.web.reactive.function.client.WebClient
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OpenSearchAdapterTest {
    @Test
    fun `markdown links and images keep their labels only`() {
        val text = OpenSearchAdapter.searchableText("# 제목\n![고양이](https://x.io/a.png) and [docs](https://d.io/p?q=1) **bold**")
        assertTrue("고양이" in text && "docs" in text && "bold" in text)
        assertFalse("x.io" in text || "d.io" in text)
        assertEquals("a  b", OpenSearchAdapter.searchableText("a ](b"))
        assertEquals(" x not a link) y", OpenSearchAdapter.searchableText("[x](not a link) y"))
    }

    @Test
    fun `only numbered indexes of the alias are its own`() {
        assertTrue(OpenSearchAdapter.ownedIndex("posts", "posts-17"))
        assertFalse(OpenSearchAdapter.ownedIndex("posts", "posts-archive"))
        assertFalse(OpenSearchAdapter.ownedIndex("posts", "posts-"))
        assertFalse(OpenSearchAdapter.ownedIndex("posts", "other-1"))
    }

    @Test
    fun `credentials are percent-decoded and kept out of the settings text`() {
        assertEquals("avnadmin" to "p@ss+1", SearchConfig.credentials("avnadmin:p%40ss+1"))
        val props = SearchProperties(enabled = true, url = "https://avnadmin:p%40ss@h:1")
        assertFalse("p%40ss" in props.toString())
    }

    private fun post(
        id: String,
        title: String,
        content: String,
        createdAt: String = "2023-11-14T22:13:20Z",
    ) = PostView(
        id = id,
        authorId = "a",
        authorNickname = null,
        authorAvatarUrl = null,
        title = title,
        content = content,
        createdAt = Instant.parse(createdAt),
        likeCount = 0,
    )

    /** Two posts on the edges of 14 November 2023 (UTC). */
    private suspend fun keepsTheDates(
        index: OpenSearchAdapter,
        refresh: suspend () -> Unit,
    ) {
        index.upsert(
            listOf(
                post("t1", "거북이", "느린 거북이", "2023-11-14T00:00:00Z"),
                post("t2", "거북이", "느린 거북이", "2023-11-15T00:00:00Z"),
            ),
        )
        refresh()
        for ((from, to, want) in listOf(
            Triple("2023-11-14", "2023-11-14", listOf("t1")),
            Triple("2023-11-15", null, listOf("t2")),
            Triple(null, "2023-11-13", emptyList()),
            Triple(null, null, listOf("t2", "t1")),
        )) {
            val found = index.search(SearchText.parse("거북이"), PageQuery.of(), DateRange.parse(from, to))
            assertEquals(want to want.size.toLong(), found, "$from $to")
        }
        val second = index.search(SearchText.parse("거북이"), PageQuery.of(1, 1), DateRange.ALL)
        assertEquals(listOf("t1") to 2L, second, "the second page starts after the first")
    }

    /** Runs against a real engine when TEST_OPENSEARCH_URL is set (no credentials), with the standard analyzer. */
    @Test
    fun `index, search and rebuild on a real engine`() {
        val url = System.getenv("TEST_OPENSEARCH_URL")
        assumeTrue(url != null, "TEST_OPENSEARCH_URL not set")
        val name = "test-posts-${UUID.randomUUID().toString().replace("-", "")}"
        val client = WebClient.builder().baseUrl(url!!.trimEnd('/') + "/").build()
        val index =
            OpenSearchAdapter(
                client,
                SearchProperties(enabled = true, url = url, index = name, analyzer = SearchProperties.Analyzer.STANDARD),
            )

        suspend fun get(path: String) =
            client
                .get()
                .uri(path)
                .retrieve()
                .bodyToMono(String::class.java)
                .awaitSingle()

        suspend fun refresh() =
            client
                .post()
                .uri("$name/_refresh")
                .retrieve()
                .toBodilessEntity()
                .awaitSingle()
        runBlocking {
            // given
            index.ensureReady()
            index.upsert(listOf(post("p1", "고양이 사진", "우리 집 고양이 ![사진](https://cdn.example.com/cat.png)"), post("p2", "강아지", "산책")))
            refresh()
            // then
            assertEquals(listOf("p1") to 1L, index.search(SearchText.parse("고양이"), PageQuery.of(), DateRange.ALL))
            assertEquals(
                0L,
                index.search(SearchText.parse("example"), PageQuery.of(), DateRange.ALL).second,
                "link targets are not searched",
            )

            keepsTheDates(index) { refresh() }

            // when: a rebuild keeps a write made while it runs
            val new = index.beginRebuild()
            index.upsert(listOf(post("p3", "고양이 간식", "새 글")))
            index.backfill(listOf(post("p1", "고양이 사진", "오래된 사본"), post("p2", "강아지", "산책")))
            index.finishRebuild(new)
            index.remove(listOf("p2", "missing"))
            refresh()
            // then
            val (hits, total) = index.search(SearchText.parse("고양이"), PageQuery.of(), DateRange.ALL)
            assertEquals(2L, total)
            assertTrue("p3" in hits)
            assertEquals(0L, index.search(SearchText.parse("강아지"), PageQuery.of(), DateRange.ALL).second)
            assertTrue("\"$new\"" in get("_alias/$name") && "\"$new\"" in get("_alias/$name-write"))
            assertFalse("\"$name-1\"" in get("_cat/indices/$name-*?format=json"), "the old index is deleted")

            // when: a failed rebuild gives the writes back and leaves another index of the prefix alone
            client
                .put()
                .uri("$name-archive")
                .retrieve()
                .toBodilessEntity()
                .awaitSingle()
            val failed = index.beginRebuild()
            index.abortRebuild(failed)
            // then
            assertTrue("\"$new\"" in get("_alias/$name-write"))
            val left = get("_cat/indices/$name-*?format=json")
            assertTrue("$name-archive" in left)
            assertFalse(failed in left)

            client
                .delete()
                .uri("$new,$name-archive")
                .retrieve()
                .toBodilessEntity()
                .awaitSingle()
        }
    }
}
