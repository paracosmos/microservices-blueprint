package com.matoo.board.adapter.out.client

import com.matoo.board.adapter.out.client.dto.SignedUploadResponse
import com.matoo.board.application.model.StoredObjectHead
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import kotlinx.coroutines.withContext
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.io.buffer.DataBuffer
import org.springframework.core.io.buffer.DataBufferUtils
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.util.UriUtils
import reactor.core.publisher.Mono
import java.io.InputStream
import java.nio.charset.StandardCharsets

@RegisterReflectionForBinding(SignedUploadResponse::class)
@Component
class SupabaseStorageClient(
    @Qualifier("supabaseWebClient")
    private val webClient: WebClient,
    @Value("\${cloud.supabase.storage.url}") private val supabaseUrl: String,
    @Value("\${cloud.supabase.storage.bucket}") private val bucketName: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val baseUrl: String = supabaseUrl.trimEnd('/')

    fun publicUrl(key: String): String {
        val encodedKey = UriUtils.encodePath(key, StandardCharsets.UTF_8)
        return "$baseUrl/storage/v1/object/public/$bucketName/$encodedKey"
    }

    suspend fun putObject(
        key: String,
        inputStream: InputStream,
        contentType: String,
    ) {
        val bytes = withContext(ioDispatcher) { inputStream.readAllBytes() }
        val encodedKey = UriUtils.encodePath(key, StandardCharsets.UTF_8)
        webClient
            .post()
            .uri("/storage/v1/object/$bucketName/$encodedKey")
            .contentType(MediaType.parseMediaType(contentType))
            .bodyValue(bytes)
            .retrieve()
            .toBodilessEntity()
            .awaitSingle()
    }

    suspend fun getObjectBytes(key: String): ByteArray {
        val encodedKey = UriUtils.encodePath(key, StandardCharsets.UTF_8)
        return webClient
            .get()
            .uri("/storage/v1/object/$bucketName/$encodedKey")
            .retrieve()
            .bodyToMono(ByteArray::class.java)
            .awaitSingle()
    }

    suspend fun deleteObject(key: String) {
        val encodedKey = UriUtils.encodePath(key, StandardCharsets.UTF_8)
        webClient
            .delete()
            .uri("/storage/v1/object/$bucketName/$encodedKey")
            .retrieve()
            .toBodilessEntity()
            .awaitSingle()
    }

    suspend fun objectExists(key: String): Boolean {
        val encodedKey = UriUtils.encodePath(key, StandardCharsets.UTF_8)
        val exist =
            webClient
                .get()
                .uri("/storage/v1/object/info/$bucketName/$encodedKey")
                .exchangeToMono { resp ->
                    resp.toBodilessEntity()
                }.awaitSingle()
        return when {
            exist.statusCode.is2xxSuccessful -> true
            exist.statusCode == HttpStatus.NOT_FOUND -> false
            else -> false
        }
    }

    // A ranged GET: the total comes from Content-Range, and the body is cut at [length] even if the range is ignored.
    suspend fun readHead(
        key: String,
        length: Int,
    ): StoredObjectHead? {
        val encodedKey = UriUtils.encodePath(key, StandardCharsets.UTF_8)
        return webClient
            .get()
            .uri("/storage/v1/object/$bucketName/$encodedKey")
            .header(HttpHeaders.RANGE, "bytes=0-${length - 1}")
            .exchangeToMono { resp ->
                if (!resp.statusCode().is2xxSuccessful) {
                    resp.releaseBody().then(Mono.empty())
                } else {
                    val headers = resp.headers().asHttpHeaders()
                    val size =
                        headers.getFirst(HttpHeaders.CONTENT_RANGE)?.substringAfterLast('/')?.toLongOrNull()
                            ?: headers.contentLength
                    DataBufferUtils
                        .takeUntilByteCount(resp.bodyToFlux(DataBuffer::class.java), length.toLong())
                        .let { DataBufferUtils.join(it) }
                        .map { buffer ->
                            try {
                                StoredObjectHead(size, ByteArray(buffer.readableByteCount()).also { buffer.read(it) })
                            } finally {
                                DataBufferUtils.release(buffer)
                            }
                        }.defaultIfEmpty(StoredObjectHead(size, ByteArray(0)))
                }
            }.awaitSingleOrNull()
    }

    suspend fun createSignedUploadUrl(
        key: String,
        upsert: Boolean = false,
    ): SignedUploadResponse {
        val encodedKey = UriUtils.encodePath(key, StandardCharsets.UTF_8)
        val res =
            webClient
                .post()
                .uri("/storage/v1/object/upload/sign/$bucketName/$encodedKey")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(mapOf("upsert" to upsert))
                .retrieve()
                .bodyToMono(SignedUploadResponse::class.java)
                .awaitSingle()
        return res.copy(url = baseUrl + "/storage/v1" + res.url)
    }
}
