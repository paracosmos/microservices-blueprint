package com.matoo.board.adapter.out.client

import kotlinx.coroutines.runBlocking
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import software.amazon.awssdk.core.ResponseInputStream
import software.amazon.awssdk.http.AbortableInputStream
import software.amazon.awssdk.services.s3.S3AsyncClient
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.GetObjectRequest
import software.amazon.awssdk.services.s3.model.GetObjectResponse
import software.amazon.awssdk.services.s3.model.S3Exception
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class S3StorageClientReadHeadTest {
    private val s3: S3Client = mock(S3Client::class.java)
    private val client =
        S3StorageClient(s3, mock(S3AsyncClient::class.java), mock(S3Presigner::class.java), "bucket", "https://cdn.example")

    private fun stream(
        response: GetObjectResponse,
        body: String,
    ) = ResponseInputStream(response, AbortableInputStream.create(body.byteInputStream()))

    @Test
    fun `reads the total from Content-Range and the first bytes`() =
        runBlocking {
            `when`(s3.getObject(any(GetObjectRequest::class.java)))
                .thenReturn(stream(GetObjectResponse.builder().contentRange("bytes 0-3/99").build(), "abcd"))

            val head = client.readHead("files/a.png", 4)

            assertEquals(99L, head?.size)
            assertContentEquals("abcd".toByteArray(), head?.prefix)
        }

    @Test
    fun `falls back to the content length`() =
        runBlocking {
            `when`(s3.getObject(any(GetObjectRequest::class.java)))
                .thenReturn(stream(GetObjectResponse.builder().contentLength(3).build(), "abc"))

            assertEquals(3L, client.readHead("files/a.png", 4)?.size)
        }

    @Test
    fun `a missing object reads as null, other errors propagate`() {
        `when`(s3.getObject(any(GetObjectRequest::class.java)))
            .thenThrow(S3Exception.builder().statusCode(404).build())
        assertNull(runBlocking { client.readHead("files/a.png", 4) })

        `when`(s3.getObject(any(GetObjectRequest::class.java)))
            .thenThrow(S3Exception.builder().statusCode(500).build())
        assertFailsWith<S3Exception> { runBlocking { client.readHead("files/a.png", 4) } }
    }
}
