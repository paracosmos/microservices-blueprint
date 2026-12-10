package com.matoo.board.infrastructure.storage

import com.matoo.board.adapter.out.storage.S3StorageAdapter
import com.matoo.board.adapter.out.storage.SupabaseStorageAdapter
import com.matoo.board.domain.model.StorageProvider
import kotlinx.coroutines.runBlocking
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StorageConfigTest {
    private var last: ClientRequest? = null
    private val builder =
        WebClient.builder().exchangeFunction { request ->
            last = request
            Mono.just(ClientResponse.create(HttpStatus.OK).body("[]").build())
        }

    private fun supabase(key: String) =
        StorageProperties(
            enabled = true,
            provider = StorageProvider.SUPABASE,
            bucket = "files",
            supabase = StorageProperties.Supabase(url = "https://ref.supabase.co", secretKey = key),
        )

    @Test
    fun `the provider setting picks the adapter`() {
        StorageConfig().use { config ->
            assertIs<SupabaseStorageAdapter>(config.fileStoragePort(supabase("sb_secret_x"), builder))
            val s3 =
                StorageProperties(
                    provider = StorageProvider.S3,
                    bucket = "files",
                    s3 = StorageProperties.S3(endpoint = "http://localhost:4566"),
                )
            assertIs<S3StorageAdapter>(config.fileStoragePort(s3, builder))
        }
    }

    @Test
    fun `storage on with a needed key empty stops startup with its name`() {
        val error = assertFailsWith<IllegalStateException> { StorageConfig().fileStoragePort(supabase(""), builder) }

        assertTrue(error.message!!.contains("APP__STORAGE__SUPABASE__SECRET_KEY"))
    }

    @Test
    fun `a secret key goes in apikey only, the legacy service_role key also as a bearer token`() {
        runBlocking { StorageConfig().fileStoragePort(supabase("sb_secret_x"), builder).delete("k") }
        assertEquals("sb_secret_x", last?.headers()?.getFirst("apikey"))
        assertNull(last?.headers()?.getFirst(HttpHeaders.AUTHORIZATION))

        runBlocking { StorageConfig().fileStoragePort(supabase("eyJ.legacy.jwt"), builder).delete("k") }
        assertEquals("Bearer eyJ.legacy.jwt", last?.headers()?.getFirst(HttpHeaders.AUTHORIZATION))
    }

    private inline fun <T> StorageConfig.use(block: (StorageConfig) -> T): T =
        try {
            block(this)
        } finally {
            destroy()
        }
}
