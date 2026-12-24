package com.matoo.core.storage

import kotlinx.coroutines.runBlocking
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientResponseException
import reactor.core.publisher.Mono
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SupabaseStorageClientReadHeadTest {
    private var last: ClientRequest? = null

    private fun client(response: () -> ClientResponse): SupabaseStorageClient {
        val webClient =
            WebClient
                .builder()
                .baseUrl(BASE)
                .exchangeFunction { request ->
                    last = request
                    Mono.just(response())
                }.build()
        return SupabaseStorageClient(webClient, BASE, "bucket", "$BASE/storage/v1/object/public/bucket")
    }

    @Test
    fun `reads the total from Content-Range, the stored type and the first bytes`() =
        runBlocking {
            val head =
                client {
                    ClientResponse
                        .create(HttpStatus.PARTIAL_CONTENT)
                        .header(HttpHeaders.CONTENT_RANGE, "bytes 0-3/99")
                        .header(HttpHeaders.CONTENT_TYPE, "image/png")
                        .body("abcd")
                        .build()
                }.readHead("files/a.png", 4)

            assertEquals("bytes=0-3", last?.headers()?.getFirst(HttpHeaders.RANGE))
            assertEquals(99L, head?.size)
            assertEquals("image/png", head?.contentType)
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
            assertNull(client { ClientResponse.create(HttpStatus.BAD_REQUEST).build() }.readHead("files/a.png", 4))
        }

    @Test
    fun `a store error is an error, not a missing object`() {
        assertFailsWith<WebClientResponseException> {
            runBlocking { client { ClientResponse.create(HttpStatus.SERVICE_UNAVAILABLE).build() }.readHead("files/a.png", 4) }
        }
    }

    @Test
    fun `put replaces an object already there`() =
        runBlocking {
            client { ClientResponse.create(HttpStatus.OK).body("{}").build() }.putObject("avatars/a", "image/webp", byteArrayOf(1))

            assertEquals(HttpMethod.POST, last?.method())
            assertEquals("$BASE/storage/v1/object/bucket/avatars/a", last?.url().toString())
            assertEquals(
                listOf("image/webp", "max-age=3600", "true"),
                listOf(HttpHeaders.CONTENT_TYPE, HttpHeaders.CACHE_CONTROL, "x-upsert").map { last?.headers()?.getFirst(it) },
            )
        }

    @Test
    fun `delete uses the bulk remove endpoint, which accepts a missing object`() =
        runBlocking {
            client { ClientResponse.create(HttpStatus.OK).body("[]").build() }.deleteObject("files/a.png")

            assertEquals(HttpMethod.DELETE, last?.method())
            assertEquals("$BASE/storage/v1/object/bucket", last?.url().toString())
        }

    @Test
    fun `the signed upload URL is absolute and keeps the token`() =
        runBlocking {
            val url =
                client {
                    ClientResponse
                        .create(HttpStatus.OK)
                        .header(HttpHeaders.CONTENT_TYPE, "application/json")
                        .body("""{"url":"/object/upload/sign/bucket/files/a.png?token=t1"}""")
                        .build()
                }.createSignedUploadUrl("files/a.png")

            assertEquals("$BASE/storage/v1/object/upload/sign/bucket/files/a.png?token=t1", url)
            assertEquals("$BASE/storage/v1/object/upload/sign/bucket/files/a.png", last?.url().toString())
        }

    @Test
    fun `public URLs encode the key`() {
        assertEquals("$BASE/storage/v1/object/public/bucket/files/a%20b.png", client { error("unused") }.publicUrl("files/a b.png"))
    }

    private companion object {
        const val BASE = "https://example.supabase.co"
    }
}
