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
            assertIs<SupabaseStorageAdapter>(config.fileStoragePort(supabase("eyJ.service_role"), builder))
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
    fun `the service_role key goes in apikey and as a bearer token`() {
        runBlocking { StorageConfig().fileStoragePort(supabase("eyJ.service_role"), builder).delete("k") }
        assertEquals("eyJ.service_role", last?.headers()?.getFirst("apikey"))
        assertEquals("Bearer eyJ.service_role", last?.headers()?.getFirst(HttpHeaders.AUTHORIZATION))
    }

    @Test
    fun `an sb_ key stops startup`() {
        val error = assertFailsWith<IllegalStateException> { StorageConfig().fileStoragePort(supabase("sb_secret_x"), builder) }

        assertTrue(error.message!!.contains("service_role"))
    }

    private inline fun <T> StorageConfig.use(block: (StorageConfig) -> T): T =
        try {
            block(this)
        } finally {
            destroy()
        }
}
