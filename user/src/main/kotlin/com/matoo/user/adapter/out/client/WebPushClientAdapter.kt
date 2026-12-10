package com.matoo.user.adapter.out.client

import com.matoo.user.application.model.PushSubscribeCommand
import com.matoo.user.application.port.out.PushDelivery
import com.matoo.user.application.port.out.WebPushSenderPort
import com.matoo.user.domain.model.notification.PushSubscription
import com.matoo.user.infrastructure.config.webpush.WebPushProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.martijndwars.webpush.Encoding
import nl.martijndwars.webpush.Notification
import nl.martijndwars.webpush.PushService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Sends RFC 8291 (aes128gcm) messages with RFC 8292 VAPID through web-push-java. */
@Component
class WebPushClientAdapter(
    private val props: WebPushProperties,
) : WebPushSenderPort {
    companion object {
        /** How long a push service keeps an undelivered message (RFC 8030 section 5.2). */
        private const val TTL_SECONDS = 86_400

        /** Per message; the sends to one member run side by side. */
        private const val TIMEOUT_SECONDS = 5L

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

    // Built on first send, so empty VAPID keys are fine while push is off.
    private val pushService: PushService by lazy {
        PushService().apply {
            subject = props.vapid.contact
            setKeyPair(props.keyPair())
        }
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
        val notification =
            Notification(
                subscription.endpoint,
                subscription.p256dh,
                subscription.auth,
                payloadJson.toByteArray(),
                TTL_SECONDS,
            )
        return withContext(Dispatchers.IO) {
            val future = pushService.sendAsync(notification, Encoding.AES128GCM)
            val response =
                try {
                    future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                } catch (e: TimeoutException) {
                    future.cancel(true)
                    throw e
                }
            delivery(response.statusLine.statusCode)
        }
    }
}
