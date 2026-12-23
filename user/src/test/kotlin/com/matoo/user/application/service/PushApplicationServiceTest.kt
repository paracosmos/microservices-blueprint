package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.application.model.PushNotice
import com.matoo.user.application.model.PushSubscribeCommand
import com.matoo.user.application.model.Restorable
import com.matoo.user.application.port.out.PushDelivery
import com.matoo.user.application.port.out.PushSubscriptionCommandPort
import com.matoo.user.application.port.out.PushSubscriptionQueryPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.application.port.out.WebPushSenderPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.notification.PushSubscription
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.user.User
import com.matoo.user.support.NoopTxExecutor
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.util.Collections
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PushApplicationServiceTest {
    private val p256dh = "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4"
    private val auth = "BTBZMqHH6r4Tts7J_aSIgg"

    private class Users(
        val active: MutableSet<String>,
    ) : UserQueryPort {
        override fun findById(id: String): User? =
            if (id in
                active
            ) {
                User.create(userId = id, email = "$id@example.com", name = id, locale = SupportedLocale.EN)
            } else {
                null
            }

        override fun findByEmail(email: String): User? = null

        override fun findByIdentity(
            provider: ProviderKey,
            providerUid: String,
        ): User? = null

        override fun existsByEmail(email: String) = false

        override fun existsActiveAdmin() = false

        override fun hasAnyUser() = true

        override fun findRestorable(
            email: String,
            since: Instant,
        ): Restorable? = null
    }

    /** Rows as (member, subscription, active), latest last. */
    private class Subs :
        PushSubscriptionCommandPort,
        PushSubscriptionQueryPort {
        val rows = mutableListOf<Triple<String, PushSubscribeCommand, Boolean>>()

        override fun upsert(
            userId: String,
            command: PushSubscribeCommand,
            keep: Int,
        ) {
            rows.removeIf { it.second.endpoint == command.endpoint }
            rows.add(Triple(userId, command, true))
            val mine = rows.filter { it.first == userId }
            mine.take((mine.size - keep).coerceAtLeast(0)).forEach { rows.remove(it) }
        }

        override fun deactivateByEndpoint(
            userId: String,
            endpoint: String,
        ) = set { it.first == userId && it.second.endpoint == endpoint }

        override fun deactivateByEndpointGlobal(endpoint: String) = set { it.second.endpoint == endpoint }

        private fun set(match: (Triple<String, PushSubscribeCommand, Boolean>) -> Boolean) {
            rows.replaceAll { if (match(it)) it.copy(third = false) else it }
        }

        override fun findActiveByUserId(
            userId: String,
            limit: Int,
        ): List<PushSubscription> =
            rows
                .asReversed()
                .filter { it.first == userId && it.third }
                .take(limit)
                .map { PushSubscription("id", it.first, it.second.endpoint, it.second.p256dh, it.second.auth, true) }
    }

    /** Answers by the endpoint's last path segment: `gone`, `down` or delivered. */
    private class Sender : WebPushSenderPort {
        val sent: MutableList<Pair<String, String>> = Collections.synchronizedList(mutableListOf())

        override suspend fun send(
            subscription: PushSubscription,
            payloadJson: String,
        ): PushDelivery {
            sent.add(subscription.endpoint to payloadJson)
            return when (subscription.endpoint.substringAfterLast('/')) {
                "gone" -> PushDelivery.GONE
                "down" -> error("push service down")
                else -> PushDelivery.DELIVERED
            }
        }
    }

    private val users = Users(mutableSetOf("author", "other"))
    private val subs = Subs()
    private val sender = Sender()
    private val service = PushApplicationService(subs, subs, sender, users, JsonMapper.builder().build(), NoopTxExecutor())

    private fun sub(last: String) = PushSubscribeCommand.of("https://fcm.googleapis.com/fcm/send/$last", p256dh, auth)

    private fun active(user: String) = subs.findActiveByUserId(user, 100).map { it.endpoint.substringAfterLast('/') }.toSet()

    @Test
    fun `push reaches active subscriptions and drops gone ones`() =
        runBlocking {
            listOf("a", "gone", "down", "off").forEach { service.subscribe("author", sub(it)) }
            service.unsubscribe("author", "https://fcm.googleapis.com/fcm/send/off")
            // Another member cannot switch off the author's subscription.
            service.unsubscribe("other", "https://fcm.googleapis.com/fcm/send/a")

            service.sendToUser("author", "/posts/p1") { PushNotice("title in ${it.tag}", "body") }
            assertEquals(3, sender.sent.size)
            assertTrue(
                sender.sent.all {
                    it.second == """{"title":"title in en","body":"body","url":"/posts/p1"}"""
                },
            )
            assertEquals(setOf("a", "down"), active("author"))

            // An endpoint subscribed again moves to the new member.
            service.subscribe("other", sub("a"))
            assertEquals(setOf("down"), active("author"))
        }

    @Test
    fun `withdrawn members get nothing and cannot subscribe`() =
        runBlocking {
            service.subscribe("author", sub("a"))
            users.active.remove("author")
            service.sendToUser("author") { PushNotice("t", "b") }
            assertTrue(sender.sent.isEmpty())
            val e = assertThrows<DomainException> { service.subscribe("author", sub("b")) }
            assertEquals(ErrorCode.NOT_FOUND, e.errorCode)
        }

    @Test
    fun `one send reaches the latest targets and a member keeps the latest subscriptions`() =
        runBlocking {
            repeat(PushApplicationService.MAX_SUBSCRIPTIONS + 3) { service.subscribe("author", sub("s$it")) }
            assertEquals(PushApplicationService.MAX_SUBSCRIPTIONS, subs.rows.size)
            service.sendToUser("author") { PushNotice("t", "b") }
            assertEquals(PushApplicationService.MAX_TARGETS, sender.sent.size)
            assertTrue(sender.sent.none { it.first.endsWith("/s0") })
        }
}
