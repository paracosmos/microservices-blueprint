package com.matoo.core.storage

import kotlinx.coroutines.runBlocking
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.S3Configuration
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest
import software.amazon.awssdk.services.s3.model.PutObjectRequest
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import java.net.URI
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Presigning is local signing, so a real presigner runs here without a store. */
class S3StorageAdapterTest {
    private val s3: S3Client = mock(S3Client::class.java)
    private val presigner =
        S3Presigner
            .builder()
            .region(Region.AP_NORTHEAST_2)
            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("id", "secret")))
            .endpointOverride(URI.create("http://localhost:4566"))
            .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
            .build()
    private val adapter = S3StorageAdapter(S3StorageClient(s3, presigner, "files", "https://cdn.example"))

    @Test
    fun `signs a path-style PUT bound to the type and length`() =
        runBlocking {
            val upload = adapter.signUpload("files/a.png", "image/png", 4)

            assertEquals("PUT", upload.method)
            assertEquals(
                mapOf("Content-Type" to "image/png", "Content-Disposition" to "inline", "If-None-Match" to "*"),
                upload.headers,
            )
            assertEquals(300, upload.expiresIn)
            assertTrue(upload.uploadUrl.startsWith("http://localhost:4566/files/files/a.png?"), upload.uploadUrl)
            assertTrue(upload.uploadUrl.contains("content-disposition%3Bcontent-length%3Bcontent-type"), upload.uploadUrl)
            assertTrue(upload.uploadUrl.contains("if-none-match"), upload.uploadUrl)
        }

    @Test
    fun `puts the bytes with their type and gives up after 7 seconds`() =
        runBlocking {
            adapter.put("avatars/a", "image/webp", byteArrayOf(1, 2))

            val sent = ArgumentCaptor.forClass(PutObjectRequest::class.java)
            verify(s3).putObject(sent.capture(), any(RequestBody::class.java))
            val request = sent.value
            assertEquals(
                listOf("files", "avatars/a", "image/webp", "inline", "max-age=3600"),
                listOf(request.bucket(), request.key(), request.contentType(), request.contentDisposition(), request.cacheControl()),
            )
            assertEquals(
                Duration.ofSeconds(7),
                request
                    .overrideConfiguration()
                    .get()
                    .apiCallTimeout()
                    .get(),
            )
        }

    @Test
    fun `deletes the key in the bucket and serves from the public base`() =
        runBlocking {
            adapter.delete("files/a.png")

            verify(s3).deleteObject(any(DeleteObjectRequest::class.java))
            assertEquals("https://cdn.example/files/a.png", adapter.publicUrl("files/a.png"))
        }
}
