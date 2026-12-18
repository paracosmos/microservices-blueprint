package com.matoo.board.infrastructure.storage

import com.matoo.board.domain.model.StorageProvider
import io.netty.channel.ChannelOption
import kotlinx.coroutines.runBlocking
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import software.amazon.awssdk.auth.credentials.AnonymousCredentialsProvider
import software.amazon.awssdk.regions.Region
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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
            assertEquals(StorageProvider.SUPABASE, config.fileStoragePort(supabase("eyJ.service_role"), builder).provider())
            val s3 =
                StorageProperties(
                    provider = StorageProvider.S3,
                    bucket = "files",
                    s3 = StorageProperties.S3(endpoint = "http://localhost:4566"),
                )
            val off = config.fileStoragePort(s3, builder)
            assertEquals(StorageProvider.S3 to false, off.provider() to off.enabled)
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

    @Test
    fun `supabase calls give up after 10 seconds with 3 to connect`() {
        val http = StorageConfig().storageHttpClient().configuration()

        assertEquals(Duration.ofSeconds(10), http.responseTimeout())
        assertEquals(3000, http.options()[ChannelOption.CONNECT_TIMEOUT_MILLIS])
    }

    @Test
    fun `s3 calls give up after 10 seconds`() {
        StorageConfig().s3ApiClient(Region.AP_NORTHEAST_2, AnonymousCredentialsProvider.create(), null).use { client ->
            val override = client.serviceClientConfiguration().overrideConfiguration()

            assertEquals(Duration.ofSeconds(10), override.apiCallTimeout().get())
            assertEquals(Duration.ofSeconds(10), override.apiCallAttemptTimeout().get())
        }
    }

    private inline fun <T> StorageConfig.use(block: (StorageConfig) -> T): T =
        try {
            block(this)
        } finally {
            destroy()
        }
}
