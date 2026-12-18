package com.matoo.board.infrastructure.storage

import com.matoo.board.adapter.out.client.S3StorageClient
import com.matoo.board.adapter.out.client.SupabaseStorageClient
import com.matoo.board.adapter.out.client.dto.SignedUploadResponse
import com.matoo.board.adapter.out.storage.GuardedFileStorage
import com.matoo.board.adapter.out.storage.S3StorageAdapter
import com.matoo.board.adapter.out.storage.SupabaseStorageAdapter
import com.matoo.board.application.port.out.file.FileStoragePort
import com.matoo.board.domain.model.StorageProvider
import io.netty.channel.ChannelOption
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding
import org.springframework.beans.factory.DisposableBean
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpHeaders
import org.springframework.http.client.reactive.ReactorClientHttpConnector
import org.springframework.web.reactive.function.client.WebClient
import reactor.netty.http.client.HttpClient
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.http.apache.ApacheHttpClient
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.S3Configuration
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import java.net.URI
import java.time.Duration

/**
 * Builds the one storage adapter that APP__STORAGE__PROVIDER names.
 * Chosen at run time in the bean method, not by a bean condition: a native image fixes conditions at build time.
 */
@Configuration
@RegisterReflectionForBinding(SignedUploadResponse::class)
@EnableConfigurationProperties(StorageProperties::class)
class StorageConfig : DisposableBean {
    private val closeables = mutableListOf<AutoCloseable>()

    @Bean
    fun fileStoragePort(
        props: StorageProperties,
        @Qualifier("externalWebClientBuilder") webClientBuilder: WebClient.Builder,
    ): FileStoragePort {
        val missing = props.missing()
        check(!props.enabled || missing.isEmpty()) { "File storage is on (APP__STORAGE__ENABLED) but needs ${missing.joinToString()}" }
        val store = store(props, webClientBuilder)
        return GuardedFileStorage(store, props.enabled)
    }

    private fun store(
        props: StorageProperties,
        webClientBuilder: WebClient.Builder,
    ): FileStoragePort =
        when (props.provider) {
            StorageProvider.SUPABASE -> SupabaseStorageAdapter(supabaseClient(props, webClientBuilder))
            StorageProvider.S3 -> S3StorageAdapter(s3Client(props))
        }

    override fun destroy() = closeables.forEach { it.close() }

    private fun supabaseClient(
        props: StorageProperties,
        webClientBuilder: WebClient.Builder,
    ): SupabaseStorageClient {
        val key = props.supabase.secretKey
        // Storage wants the service_role JWT both as apikey and as a bearer token.
        val webClient =
            webClientBuilder
                .clone()
                .clientConnector(ReactorClientHttpConnector(storageHttpClient()))
                .baseUrl(props.supabase.url.trimEnd('/'))
                .defaultHeader("apikey", key)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer $key")
                .build()
        return SupabaseStorageClient(webClient, props.supabase.url, props.bucket, props.publicBase())
    }

    // Built while storage is off as well (empty settings), but never called then.
    private fun s3Client(props: StorageProperties): S3StorageClient {
        val s3 = props.s3
        val region = Region.of(s3.region.ifBlank { DEFAULT_REGION })
        val endpoint = s3.endpoint.takeIf { it.isNotBlank() }?.let(URI::create)
        val credentials = credentials(s3)
        val client = s3ApiClient(region, credentials, endpoint)
        val presigner =
            S3Presigner
                .builder()
                .region(region)
                .credentialsProvider(credentials)
                .apply {
                    endpoint?.let {
                        endpointOverride(it)
                        serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                    }
                }.build()
        closeables += client
        closeables += presigner
        return S3StorageClient(client, presigner, props.bucket, props.publicBase())
    }

    internal fun storageHttpClient(): HttpClient =
        HttpClient
            .create()
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, CONNECT_TIMEOUT.toMillis().toInt())
            .responseTimeout(CALL_TIMEOUT)

    internal fun s3ApiClient(
        region: Region,
        credentials: AwsCredentialsProvider,
        endpoint: URI?,
    ): S3Client =
        S3Client
            .builder()
            .region(region)
            .credentialsProvider(credentials)
            .httpClientBuilder(ApacheHttpClient.builder().connectionTimeout(CONNECT_TIMEOUT))
            .overrideConfiguration { it.apiCallTimeout(CALL_TIMEOUT).apiCallAttemptTimeout(CALL_TIMEOUT) }
            .apply { endpoint?.let { endpointOverride(it).forcePathStyle(true) } }
            .build()

    private fun credentials(s3: StorageProperties.S3): AwsCredentialsProvider =
        if (s3.accessKeyId.isBlank() || s3.secretAccessKey.isBlank()) {
            DefaultCredentialsProvider.builder().build().also { closeables += it }
        } else {
            StaticCredentialsProvider.create(AwsBasicCredentials.create(s3.accessKeyId, s3.secretAccessKey))
        }

    private companion object {
        const val DEFAULT_REGION = "ap-northeast-2"

        // A storage call gives up after this, connecting included.
        val CALL_TIMEOUT: Duration = Duration.ofSeconds(10)
        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(3)
    }
}
