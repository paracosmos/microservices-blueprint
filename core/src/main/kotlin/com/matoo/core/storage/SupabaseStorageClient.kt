package com.matoo.core.storage

import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.core.io.buffer.DataBuffer
import org.springframework.core.io.buffer.DataBufferUtils
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.util.UriUtils
import reactor.core.publisher.Mono
import java.nio.charset.StandardCharsets

/** Supabase Storage REST API for one bucket; [webClient] carries the base URL and the service key. */
class SupabaseStorageClient(
    private val webClient: WebClient,
    supabaseUrl: String,
    private val bucketName: String,
    private val publicBaseUrl: String,
) {
    private val baseUrl = supabaseUrl.trimEnd('/')

    fun publicUrl(key: String): String = "$publicBaseUrl/${encode(key)}"

    suspend fun putObject(
        key: String,
        contentType: String,
        bytes: ByteArray,
    ) {
        webClient
            .post()
            .uri("/storage/v1/object/${encode(bucketName)}/${encode(key)}")
            .header(HttpHeaders.CONTENT_TYPE, contentType)
            .header(HttpHeaders.CACHE_CONTROL, PUT_CACHE_CONTROL)
            .header("x-upsert", "true")
            .bodyValue(bytes)
            .retrieve()
            .toBodilessEntity()
            .timeout(PUT_TIMEOUT)
            .awaitSingle()
    }

    // The bulk remove endpoint answers 200 for a missing object too, so a retried delete succeeds.
    suspend fun deleteObject(key: String) {
        webClient
            .method(HttpMethod.DELETE)
            .uri("/storage/v1/object/${encode(bucketName)}")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(mapOf("prefixes" to listOf(key)))
            .retrieve()
            .toBodilessEntity()
            .awaitSingle()
    }

    // A ranged GET: the total comes from Content-Range, and the body is cut at [length] even if the range is ignored.
    suspend fun readHead(
        key: String,
        length: Int,
    ): StoredObjectHead? =
        webClient
            .get()
            .uri("/storage/v1/object/${encode(bucketName)}/${encode(key)}")
            .header(HttpHeaders.RANGE, "bytes=0-${length - 1}")
            .exchangeToMono { resp ->
                val status = resp.statusCode()
                if (status.value() == HttpStatus.NOT_FOUND.value() || status.value() == HttpStatus.BAD_REQUEST.value()) {
                    // Supabase answers a missing object with 400 or 404, depending on the version.
                    resp.releaseBody().then(Mono.empty())
                } else if (!status.is2xxSuccessful) {
                    resp.createException().flatMap { Mono.error(it) }
                } else {
                    val headers = resp.headers().asHttpHeaders()
                    val size =
                        headers.getFirst(HttpHeaders.CONTENT_RANGE)?.substringAfterLast('/')?.toLongOrNull()
                            ?: headers.contentLength
                    val contentType = headers.getFirst(HttpHeaders.CONTENT_TYPE)
                    DataBufferUtils
                        .takeUntilByteCount(resp.bodyToFlux(DataBuffer::class.java), length.toLong())
                        .let { DataBufferUtils.join(it) }
                        .map { buffer ->
                            try {
                                StoredObjectHead(size, ByteArray(buffer.readableByteCount()).also { buffer.read(it) }, contentType)
                            } finally {
                                DataBufferUtils.release(buffer)
                            }
                        }.defaultIfEmpty(StoredObjectHead(size, ByteArray(0), contentType))
                }
            }.awaitSingleOrNull()

    /** An absolute signed upload URL (its token is in the query), refused if the key already exists. */
    suspend fun createSignedUploadUrl(key: String): String {
        val res =
            webClient
                .post()
                .uri("/storage/v1/object/upload/sign/${encode(bucketName)}/${encode(key)}")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(mapOf("upsert" to false))
                .retrieve()
                .bodyToMono(SignedUploadResponse::class.java)
                .awaitSingle()
        return "$baseUrl/storage/v1${res.url}"
    }

    private fun encode(path: String): String = UriUtils.encodePath(path, StandardCharsets.UTF_8)
}
