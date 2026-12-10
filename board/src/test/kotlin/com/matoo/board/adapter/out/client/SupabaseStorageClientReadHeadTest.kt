package com.matoo.board.adapter.out.client

import kotlinx.coroutines.runBlocking
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SupabaseStorageClientReadHeadTest {
    private var lastRange: String? = null

    private fun client(response: () -> ClientResponse): SupabaseStorageClient {
        val webClient =
            WebClient
                .builder()
                .exchangeFunction { request ->
                    lastRange = request.headers().getFirst(HttpHeaders.RANGE)
                    Mono.just(response())
                }.build()
        return SupabaseStorageClient(
            webClient,
            "https://example.supabase.co",
            "bucket",
            "https://example.supabase.co/storage/v1/object/public/bucket",
        )
    }

    @Test
    fun `reads the total from Content-Range and the first bytes`() =
        runBlocking {
            val head =
                client {
                    ClientResponse
                        .create(HttpStatus.PARTIAL_CONTENT)
                        .header(HttpHeaders.CONTENT_RANGE, "bytes 0-3/99")
                        .body("abcd")
                        .build()
                }.readHead("files/a.png", 4)

            assertEquals("bytes=0-3", lastRange)
            assertEquals(99L, head?.size)
            assertContentEquals("abcd".toByteArray(), head?.prefix)
        }

    @Test
    fun `cuts the body when the range is ignored`() =
        runBlocking {
            val head =
                client {
                    ClientResponse
                        .create(HttpStatus.OK)
                        .header(HttpHeaders.CONTENT_LENGTH, "10")
                        .body("0123456789")
                        .build()
                }.readHead("files/a.png", 4)

            assertEquals(10L, head?.size)
            assertContentEquals("0123".toByteArray(), head?.prefix)
        }

    @Test
    fun `a missing object reads as null`() =
        runBlocking {
            assertNull(client { ClientResponse.create(HttpStatus.NOT_FOUND).build() }.readHead("files/a.png", 4))
        }

    private companion object {
        const val BASE = "https://example.supabase.co"
    }
}
