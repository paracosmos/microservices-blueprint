package com.matoo.board.infrastructure.storage

import com.matoo.board.domain.model.StorageProvider
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.web.util.UriUtils
import java.net.URI
import java.nio.charset.StandardCharsets

/** File storage settings (APP__STORAGE__*). Off by default; the file endpoints then answer 503. */
@ConfigurationProperties(prefix = "storage")
data class StorageProperties(
    val enabled: Boolean = false,
    val provider: StorageProvider = StorageProvider.SUPABASE,
    val bucket: String = "",
    val publicBaseUrl: String = "",
    val supabase: Supabase = Supabase(),
    val s3: S3 = S3(),
) {
    data class Supabase(
        val url: String = "",
        val secretKey: String = "",
    ) {
        override fun toString() = "Supabase(url=$url, secretKey=${mask(secretKey)})"
    }

    /** An empty endpoint means AWS; empty keys mean the AWS default credential chain. */
    data class S3(
        val region: String = "ap-northeast-2",
        val endpoint: String = "",
        val accessKeyId: String = "",
        val secretAccessKey: String = "",
    ) {
        override fun toString() =
            "S3(region=$region, endpoint=$endpoint, accessKeyId=${mask(accessKeyId)}, secretAccessKey=${mask(secretAccessKey)})"
    }

    /** Environment variables the chosen provider needs but are empty. */
    fun missing(): List<String> {
        val required =
            buildList {
                add("APP__STORAGE__BUCKET" to bucket)
                when (provider) {
                    StorageProvider.SUPABASE -> {
                        add("APP__STORAGE__SUPABASE__URL" to supabase.url.takeIf { isSecure(it) }.orEmpty())
                        add("APP__STORAGE__SUPABASE__SECRET_KEY" to supabase.secretKey)
                    }

                    StorageProvider.S3 -> {
                        add("APP__STORAGE__S3__REGION" to s3.region)
                    }
                }
            }
        // Storage answers an sb_ key from a server with 400 on the signing call (measured 2026-12-11).
        val notServiceRole =
            provider == StorageProvider.SUPABASE &&
                (supabase.secretKey.startsWith("sb_publishable_") || supabase.secretKey.startsWith("sb_secret_"))
        val halfKeys =
            provider == StorageProvider.S3 && s3.accessKeyId.isBlank() != s3.secretAccessKey.isBlank()
        val plainUrls =
            buildList {
                if (provider == StorageProvider.S3 && s3.endpoint.isNotBlank() && !isSecure(s3.endpoint)) {
                    add("an https APP__STORAGE__S3__ENDPOINT")
                }
                if (publicBaseUrl.isNotBlank() && !isSecure(publicBaseUrl)) add("an https APP__STORAGE__PUBLIC_BASE_URL")
            }
        val keyPair =
            if (halfKeys) listOf("APP__STORAGE__S3__ACCESS_KEY_ID and APP__STORAGE__S3__SECRET_ACCESS_KEY together") else emptyList()
        val notSecret =
            if (notServiceRole) {
                listOf(
                    "the service_role key in APP__STORAGE__SUPABASE__SECRET_KEY " +
                        "(Storage refuses sb_ keys from a server; or use PROVIDER=s3 with Supabase S3 access keys)",
                )
            } else {
                emptyList()
            }
        return required.filter { it.second.isBlank() }.map { it.first } + keyPair + notSecret + plainUrls
    }

    /** Base of the public object URLs: the configured one, else the provider's own public address. */
    fun publicBase(): String =
        publicBaseUrl
            .ifBlank {
                when (provider) {
                    StorageProvider.SUPABASE -> {
                        "${supabase.url.trimEnd('/')}/storage/v1/object/public/${encode(bucket)}"
                    }

                    StorageProvider.S3 -> {
                        if (s3.endpoint.isBlank()) {
                            "https://${encode(bucket)}.s3.${s3.region}.amazonaws.com"
                        } else {
                            "${s3.endpoint.trimEnd('/')}/${encode(bucket)}"
                        }
                    }
                }
            }.trimEnd('/')

    private companion object {
        val LOOPBACK = setOf("localhost", "127.0.0.1", "[::1]")

        // The key travels in a header, so only https, or http to this machine.
        fun isSecure(url: String): Boolean {
            val uri = runCatching { URI(url) }.getOrNull() ?: return false
            return uri.scheme == "https" || (uri.scheme == "http" && uri.host in LOOPBACK)
        }

        fun mask(secret: String) = if (secret.isEmpty()) "" else "****"

        fun encode(segment: String): String = UriUtils.encodePathSegment(segment, StandardCharsets.UTF_8)
    }
}
