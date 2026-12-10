package com.matoo.user.infrastructure.config.webpush

import com.matoo.user.adapter.out.client.WebPushClientAdapter
import com.matoo.user.application.port.out.PushDelivery
import org.bouncycastle.jce.ECNamedCurveTable
import org.bouncycastle.jce.interfaces.ECPrivateKey
import org.bouncycastle.jce.interfaces.ECPublicKey
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.security.KeyPairGenerator
import java.security.Security
import java.util.Base64
import kotlin.test.assertEquals

class WebPushPropertiesTest {
    private fun keys(): Pair<String, String> {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) Security.addProvider(BouncyCastleProvider())
        val gen = KeyPairGenerator.getInstance("ECDH", BouncyCastleProvider.PROVIDER_NAME)
        gen.initialize(ECNamedCurveTable.getParameterSpec("prime256v1"))
        val pair = gen.generateKeyPair()
        val enc = Base64.getUrlEncoder().withoutPadding()
        val public = (pair.public as ECPublicKey).q.getEncoded(false)
        val private =
            (pair.private as ECPrivateKey)
                .d
                .toByteArray()
                .takeLast(32)
                .toByteArray()
        return enc.encodeToString(public) to enc.encodeToString(private)
    }

    private fun props(
        public: String,
        private: String,
        subject: String = "",
    ) = WebPushProperties(enabled = true, vapid = WebPushProperties.Vapid(public, private, subject))

    @Test
    fun `startup checks the keys and the subject`() {
        val (public, private) = keys()
        assertEquals(WebPushProperties.DEFAULT_SUBJECT, props(public, private).vapid.contact)
        props(public, private, "mailto:ops@example.com")
        props(public, private, "https://example.com/contact")
        listOf("ops@example.com", "mailto:", "mailto:ops", "https:foo", "http://example.com").forEach {
            assertThrows<IllegalArgumentException>(it) { props(public, private, it) }
        }
        val (otherPublic, _) = keys()
        assertThrows<IllegalArgumentException> { props(otherPublic, private) }
        assertThrows<IllegalArgumentException> { props("", private) }
        WebPushProperties(enabled = false, vapid = WebPushProperties.Vapid("", "", ""))
    }

    @Test
    fun `push service answers map to deliveries`() {
        assertEquals(PushDelivery.DELIVERED, WebPushClientAdapter.delivery(201))
        assertEquals(PushDelivery.GONE, WebPushClientAdapter.delivery(404))
        assertEquals(PushDelivery.GONE, WebPushClientAdapter.delivery(410))
        listOf(400, 403, 429, 502).forEach { assertThrows<IllegalStateException> { WebPushClientAdapter.delivery(it) } }
    }
}
