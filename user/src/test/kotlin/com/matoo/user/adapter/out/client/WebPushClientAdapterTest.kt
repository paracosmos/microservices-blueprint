package com.matoo.user.adapter.out.client

import com.matoo.user.application.port.out.PushDelivery
import com.matoo.user.domain.model.notification.PushSubscription
import com.matoo.user.infrastructure.config.webpush.WebPushProperties
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.apache.http.client.methods.HttpPost
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigInteger
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals

class WebPushClientAdapterTest {
    private val hits = AtomicInteger()
    private val server =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                hits.incrementAndGet()
                val status =
                    exchange.requestURI.path
                        .removePrefix("/")
                        .toInt()
                if (status in 300..399) exchange.responseHeaders.add("Location", "http://127.0.0.1:${address.port}/201")
                exchange.sendResponseHeaders(status, -1)
                exchange.close()
            }
            start()
        }
    private val adapter =
        WebPushClientAdapter(WebPushProperties(enabled = false, vapid = WebPushProperties.Vapid("", "", "")))

    @AfterEach
    fun stop() {
        adapter.close()
        server.stop(0)
    }

    private fun post(status: Int) = HttpPost("http://127.0.0.1:${server.address.port}/$status")

    @Test
    fun `answers map to deliveries and redirects are not followed`() =
        runBlocking {
            assertEquals(PushDelivery.DELIVERED, adapter.deliver(post(201)))
            assertEquals(PushDelivery.GONE, adapter.deliver(post(410)))
            assertThrows<IllegalStateException> { adapter.deliver(post(403)) }
            hits.set(0)
            assertThrows<IllegalStateException> { adapter.deliver(post(302)) }
            assertEquals(1, hits.get())
        }

    @Test
    fun `push off skips the send`() =
        runBlocking {
            val sub = PushSubscription("id", "u", "https://127.0.0.1/x", "p", "a", true)
            assertEquals(PushDelivery.SKIPPED, adapter.send(sub, "{}"))
        }

    @Test
    fun `an endpoint off the allow-list is refused before any connection`() =
        runBlocking {
            val gen = KeyPairGenerator.getInstance("EC")
            gen.initialize(ECGenParameterSpec("secp256r1"))
            val pair = gen.generateKeyPair()
            val enc = Base64.getUrlEncoder().withoutPadding()
            val point = (pair.public as ECPublicKey).w
            val public = byteArrayOf(4) + point.affineX.fixed() + point.affineY.fixed()
            val private = (pair.private as ECPrivateKey).s.fixed()
            val enabled =
                WebPushClientAdapter(
                    WebPushProperties(
                        enabled = true,
                        vapid = WebPushProperties.Vapid(enc.encodeToString(public), enc.encodeToString(private)),
                    ),
                )
            val sub = PushSubscription("id", "u", "https://127.0.0.1/x", "p", "a", true)
            assertThrows<IllegalStateException> { enabled.send(sub, "{}") }
            enabled.close()
        }

    private fun BigInteger.fixed(): ByteArray = toByteArray().takeLast(32).toByteArray().let { ByteArray(32 - it.size) + it }
}
