package com.matoo.user.adapter.out.client

import com.matoo.user.application.model.PushSubscribeCommand
import com.matoo.user.application.port.out.PushDelivery
import com.matoo.user.application.port.out.WebPushSenderPort
import com.matoo.user.domain.model.notification.PushSubscription
import com.matoo.user.infrastructure.config.webpush.WebPushProperties
import jakarta.annotation.PreDestroy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import nl.martijndwars.webpush.Encoding
import nl.martijndwars.webpush.Notification
import nl.martijndwars.webpush.PushService
import org.apache.http.HttpRequest
import org.apache.http.HttpResponse
import org.apache.http.client.RedirectStrategy
import org.apache.http.client.config.RequestConfig
import org.apache.http.client.methods.HttpUriRequest
import org.apache.http.impl.nio.client.CloseableHttpAsyncClient
import org.apache.http.impl.nio.client.HttpAsyncClients
import org.apache.http.protocol.HttpContext
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.util.concurrent.TimeUnit

/**
 * Sends RFC 8291 (aes128gcm) messages with RFC 8292 VAPID: web-push-java builds the request, and one shared
 * HTTP client that never follows redirects sends it, so the allow-listed host is the only one contacted.
 */
@Component
class WebPushClientAdapter(
    private val props: WebPushProperties,
) : WebPushSenderPort {
    companion object {
        /** How long a push service keeps an undelivered message (RFC 8030 section 5.2). */
        private const val TTL_SECONDS = 86_400

        /** Per message; the sends to one member run side by side. */
        private const val TIMEOUT_SECONDS = 5L
        private const val TIMEOUT_MILLIS = 5_000
        private const val MAX_CONNECTIONS_PER_ROUTE = 50
        private const val MAX_CONNECTIONS = 200

        private val log = LoggerFactory.getLogger(WebPushClientAdapter::class.java)

        /** 2xx is delivered; 404 and 410 mean the subscription is gone; anything else is a failure. */
        @Suppress("MagicNumber")
        fun delivery(status: Int): PushDelivery =
            when (status) {
                in 200..299 -> PushDelivery.DELIVERED
                404, 410 -> PushDelivery.GONE
                else -> error("push service answered $status")
            }
    }

    // Built on first send, so empty VAPID keys are fine while push is off. keyPair() registers BouncyCastle,
    // which Notification needs to read the browser key.
    private val pushService: PushService by lazy {
        PushService().apply {
            subject = props.vapid.contact
            setKeyPair(props.keyPair())
        }
    }

    private val clientHolder: Lazy<CloseableHttpAsyncClient> =
        lazy {
            HttpAsyncClients
                .custom()
                .useSystemProperties()
                .setRedirectStrategy(NoRedirects)
                // Sends to one push service share a route; the default of 2 would queue them.
                .setMaxConnPerRoute(MAX_CONNECTIONS_PER_ROUTE)
                .setMaxConnTotal(MAX_CONNECTIONS)
                .setDefaultRequestConfig(
                    RequestConfig
                        .custom()
                        .setConnectTimeout(TIMEOUT_MILLIS)
                        .setConnectionRequestTimeout(TIMEOUT_MILLIS)
                        .setSocketTimeout(TIMEOUT_MILLIS)
                        .build(),
                ).build()
                .apply { start() }
        }
    private val client: CloseableHttpAsyncClient by clientHolder

    private object NoRedirects : RedirectStrategy {
        override fun isRedirected(
            request: HttpRequest,
            response: HttpResponse,
            context: HttpContext,
        ) = false

        override fun getRedirect(
            request: HttpRequest,
            response: HttpResponse,
            context: HttpContext,
        ): HttpUriRequest = error("redirects are not followed")
    }

    @PreDestroy
    fun close() {
        if (clientHolder.isInitialized()) client.close()
    }

    override suspend fun send(
        subscription: PushSubscription,
        payloadJson: String,
    ): PushDelivery {
        if (!props.enabled) {
            log.info("Web push is off (APP__PUSH__ENABLED); not sent")
            return PushDelivery.SKIPPED
        }
        // Checked again before any connection: only allow-listed push services are contacted.
        check(PushSubscribeCommand.isPushService(subscription.endpoint)) { "endpoint is not an allowed push service" }
        val service = pushService
        val notification =
            Notification(
                subscription.endpoint,
                subscription.p256dh,
                subscription.auth,
                payloadJson.toByteArray(),
                TTL_SECONDS,
            )
        return deliver(service.preparePost(notification, Encoding.AES128GCM))
    }

    /** Sends a prepared request without following redirects and maps the answer. */
    internal suspend fun deliver(request: HttpUriRequest): PushDelivery {
        val future = client.execute(request, null)
        return try {
            runInterruptible(Dispatchers.IO) {
                delivery(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS).statusLine.statusCode)
            }
        } finally {
            future.cancel(true)
        }
    }
}
