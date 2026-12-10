package com.matoo.user.adapter.out.client

import com.matoo.user.application.port.out.WebPushSenderPort
import com.matoo.user.domain.model.notification.PushSubscription
import com.matoo.user.infrastructure.config.webpush.WebPushProperties
import nl.martijndwars.webpush.Notification
import nl.martijndwars.webpush.PushService
import nl.martijndwars.webpush.Utils
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.security.Security

@Component
class WebPushClientAdapter(
    private val props: WebPushProperties,
) : WebPushSenderPort {
    companion object {
        private const val HTTP_STATUS_SUCCESS_MIN = 200
        private const val HTTP_STATUS_SUCCESS_MAX = 299
        private val log = LoggerFactory.getLogger(WebPushClientAdapter::class.java)
    }

    // Built on first send, so empty VAPID keys are fine while push is off.
    private val pushService: PushService by lazy {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
        PushService().apply {
            subject = props.vapid.subject
            publicKey = Utils.loadPublicKey(props.vapid.publicKey)
            privateKey = Utils.loadPrivateKey(props.vapid.privateKey)
        }
    }

    override suspend fun send(
        subscription: PushSubscription,
        payloadJson: String,
    ): Boolean {
        if (!props.enabled) {
            // true keeps the subscription: false would mark it invalid.
            log.info("Web push is off (APP__PUSH__ENABLED); not sent")
            return true
        }
        val notification =
            Notification(
                subscription.endpoint,
                subscription.p256dh,
                subscription.auth,
                payloadJson.toByteArray(),
            )
        val response = pushService.send(notification)
        return response.statusLine.statusCode in HTTP_STATUS_SUCCESS_MIN..HTTP_STATUS_SUCCESS_MAX
    }
}
