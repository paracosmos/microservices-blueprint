package com.matoo.core.support.env

import org.springframework.boot.EnvironmentPostProcessor
import org.springframework.boot.SpringApplication
import org.springframework.core.Ordered
import org.springframework.core.env.ConfigurableEnvironment
import org.springframework.core.env.MapPropertySource
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Reads the Rust services' environment names, so both runtimes take the same settings:
 *
 * - `APP_PROFILE` (local | k8s | fly): the Spring profile. No default, like Rust: a machine
 *   that forgets it fails to start instead of running as local.
 * - `APP__DATABASE__URL` (`postgres://user:password@host:port/db?query`): the datasource. A
 *   `currentSchema` query parameter also sets the Flyway and Hibernate schema.
 * - `APP__EVENTS__AMQP__URL` (`amqp://` or `amqps://user:password@host:port/vhost`): Spring AMQP.
 * - `APP__EVENTS__REDIS__URL` (`redis://` or `rediss://`): Spring Data Redis.
 * - `APP__TELEMETRY__OTLP__ENDPOINT` unset in the environment: trace sampling 0, as Rust exports no
 *   traces then.
 *
 * Runs before the config files are read, so the profile picks application-<profile>.yml.
 * [ProfileRequired] stops a start without any profile.
 */
class AppEnvironment :
    EnvironmentPostProcessor,
    Ordered {
    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE + ORDER_OFFSET

    override fun postProcessEnvironment(
        environment: ConfigurableEnvironment,
        application: SpringApplication,
    ) {
        val props = linkedMapOf<String, Any>()
        environment.getProperty(PROFILE)?.takeIf { it.isNotBlank() }?.let {
            props["spring.profiles.active"] = it
        }
        environment.getProperty(DATABASE_URL)?.takeIf { it.isNotBlank() }?.let { props.putAll(datasource(it)) }
        environment.getProperty(AMQP_URL)?.takeIf { it.isNotBlank() }?.let { props.putAll(rabbitmq(it)) }
        environment.getProperty(REDIS_URL)?.takeIf { it.isNotBlank() }?.let { props["spring.data.redis.url"] = it }
        if (environment.getProperty(OTLP_ENDPOINT).isNullOrBlank()) props[SAMPLING] = "0.0"
        if (props.isNotEmpty()) {
            environment.propertySources.addFirst(MapPropertySource(SOURCE_NAME, props))
        }
    }

    companion object {
        const val PROFILE = "APP_PROFILE"
        const val DATABASE_URL = "APP__DATABASE__URL"
        const val AMQP_URL = "APP__EVENTS__AMQP__URL"
        const val REDIS_URL = "APP__EVENTS__REDIS__URL"
        const val OTLP_ENDPOINT = "APP__TELEMETRY__OTLP__ENDPOINT"
        const val SAMPLING = "management.tracing.sampling.probability"
        private const val SOURCE_NAME = "appEnvironment"
        private const val ORDER_OFFSET = 5
        private const val DEFAULT_PORT = 5432
        private const val AMQP_PORT = 5672
        private const val AMQPS_PORT = 5671

        /** Spring datasource settings for a `postgres://` URL. */
        fun datasource(url: String): Map<String, String> {
            val uri = URI(url)
            val (user, password) = (uri.rawUserInfo ?: "").split(":", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            val port = if (uri.port > 0) uri.port else DEFAULT_PORT
            val query = uri.rawQuery?.let { "?$it" } ?: ""
            val props =
                linkedMapOf(
                    "spring.datasource.url" to "jdbc:postgresql://${uri.host}:$port${uri.rawPath}$query",
                    "spring.datasource.username" to decode(user),
                    "spring.datasource.password" to decode(password),
                )
            val schema =
                uri.rawQuery
                    ?.split("&")
                    ?.map { it.split("=", limit = 2) }
                    ?.firstOrNull { it[0] == "currentSchema" }
                    ?.getOrNull(1)
            if (schema != null) {
                props["spring.flyway.default-schema"] = schema
                props["spring.flyway.schemas"] = schema
                props["spring.jpa.properties.hibernate.default_schema"] = schema
            }
            return props
        }

        /**
         * Spring AMQP settings for an `amqp://` or `amqps://` URL. The path is the percent-encoded
         * virtual host, as in the AMQP URI spec; no path means the default `/`.
         */
        fun rabbitmq(url: String): Map<String, String> {
            // The parse error would carry the whole URL, password included.
            val uri =
                runCatching { URI(url) }.getOrElse {
                    throw IllegalArgumentException("APP__EVENTS__AMQP__URL is not a valid URI")
                }
            val tls = uri.scheme == "amqps"
            require(tls || uri.scheme == "amqp") { "APP__EVENTS__AMQP__URL must start with amqp:// or amqps://" }
            require(uri.host != null) { "APP__EVENTS__AMQP__URL has no host" }
            val (user, password) = (uri.rawUserInfo ?: "").split(":", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            val port =
                if (uri.port > 0) {
                    uri.port
                } else if (tls) {
                    AMQPS_PORT
                } else {
                    AMQP_PORT
                }
            val vhost =
                uri.rawPath
                    ?.removePrefix("/")
                    ?.takeIf { it.isNotEmpty() }
                    ?.let(::percentDecode) ?: "/"
            return linkedMapOf(
                "spring.rabbitmq.host" to uri.host,
                "spring.rabbitmq.port" to port.toString(),
                "spring.rabbitmq.username" to percentDecode(user),
                "spring.rabbitmq.password" to percentDecode(password),
                "spring.rabbitmq.virtual-host" to vhost,
                "spring.rabbitmq.ssl.enabled" to tls.toString(),
            )
        }

        private fun decode(value: String) = URLDecoder.decode(value, StandardCharsets.UTF_8)

        /** Percent-decoding only: in a URI's userinfo and path `+` is itself, not a space. */
        private fun percentDecode(value: String) = decode(value.replace("+", "%2B"))
    }
}
