package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.user.application.model.CommentNotificationCommand
import com.matoo.user.application.model.PushSubscribeCommand
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.`in`.PushUseCase
import com.matoo.user.application.port.out.NotificationDedupPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.notification.EmailMessage
import com.matoo.user.domain.model.user.User
import com.matoo.user.infrastructure.config.notification.NotificationProperties
import com.matoo.user.support.NoopTxExecutor
import kotlinx.coroutines.runBlocking
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * CommentNotificationApplicationService unit test (no infrastructure, fake ports).
 *
 * The ack policy is the core: unprocessable cases (old events, missing receiver) and send failures must all ack (true),
 * because a claimed comment would not be sent again on a redelivery. An own comment is a normal no-op without sending (ack true).
 */
class CommentNotificationApplicationServiceTest {
    private class FakeUserQueryPort(
        private val users: Map<String, User> = emptyMap(),
    ) : UserQueryPort {
        override fun findById(id: IdType): User? = users[id]

        override fun findByIdentity(
            provider: com.matoo.user.domain.model.provider.ProviderKey,
            providerUid: String,
        ): User? = null

        override fun findByEmail(email: String): User? = users.values.firstOrNull { it.email == email }

        override fun existsActiveAdmin(): Boolean = false

        override fun hasAnyUser(): Boolean = false

        override fun existsByEmail(email: String): Boolean = users.values.any { it.email == email }

        override fun findDeletedUserIdByEmail(
            email: String,
            since: Instant,
        ): IdType? = null
    }

    private class RecordingEmailUseCase(
        private val throwOnCommentMail: Boolean = false,
    ) : EmailUseCase {
        val sentTo = mutableListOf<String>()
        var lastReceiverName: String? = null
        var lastCommenterName: String? = null
        var lastPostUrl: String? = null

        override suspend fun send(message: EmailMessage) = Unit

        override suspend fun sendPasswordResetMail(
            to: String,
            code: String,
        ) = Unit

        override suspend fun sendPasswordChangedMail(to: String) = Unit

        override suspend fun sendLocalLinkCodeMail(
            to: String,
            code: String,
        ) = error("not used")

        override suspend fun sendLocalLinkedMail(to: String) = error("not used")

        override suspend fun sendEmailVerificationMail(
            to: String,
            link: String,
        ) = error("not used")

        override suspend fun sendAccountRecoveryMail(
            to: String,
            code: String,
        ) = Unit

        override suspend fun sendCommentNotificationMail(
            to: String,
            receiverName: String,
            commenterName: String,
            postUrl: String,
        ) {
            if (throwOnCommentMail) error("smtp down")
            sentTo.add(to)
            lastReceiverName = receiverName
            lastCommenterName = commenterName
            lastPostUrl = postUrl
        }
    }

    private class RecordingPushUseCase(
        private val throwOnSend: Boolean = false,
    ) : PushUseCase {
        val sentUserIds = mutableListOf<String>()

        override suspend fun subscribe(
            userId: String,
            command: PushSubscribeCommand,
        ) = Unit

        override suspend fun unsubscribe(
            userId: String,
            endpoint: String,
        ) = Unit

        override suspend fun sendToUser(
            userId: String,
            title: String,
            body: String,
            url: String?,
        ) {
            if (throwOnSend) error("push down")
            sentUserIds.add(userId)
        }
    }

    private val properties = NotificationProperties(postUrlBase = "https://example.test")

    // Remembers claimed keys like the Redis adapter, so a redelivered event is seen.
    private val claimed = mutableSetOf<String>()
    private val dedup = NotificationDedupPort { claimed.add(it) }

    private fun user(
        id: String,
        email: String,
        name: String?,
    ): User = User.create(userId = id, email = email, name = name)

    private fun service(
        query: UserQueryPort,
        email: EmailUseCase,
        push: PushUseCase,
        dedupPort: NotificationDedupPort = dedup,
    ) = CommentNotificationApplicationService(
        userQueryPort = query,
        emailUseCase = email,
        pushUseCase = push,
        txExecutor = NoopTxExecutor(),
        notificationProperties = properties,
        dedupPort = dedupPort,
    )

    private fun command(
        postAuthorId: String,
        commenterId: String = "commenter-1",
    ) = CommentNotificationCommand(
        commentId = "c-1",
        postId = "p-1",
        commenterId = commenterId,
        postAuthorId = postAuthorId,
    )

    @Test
    fun `happy path sends mail and push and acks`() =
        runBlocking {
            val email = RecordingEmailUseCase()
            val push = RecordingPushUseCase()
            val query =
                FakeUserQueryPort(
                    mapOf(
                        "author-1" to user("author-1", "author@example.test", "Author"),
                        "commenter-1" to user("commenter-1", "commenter@example.test", "Commenter"),
                    ),
                )

            val ack = service(query, email, push).notify(command(postAuthorId = "author-1"))

            assertTrue(ack)
            assertEquals(listOf("author@example.test"), email.sentTo)
            assertEquals("Author", email.lastReceiverName)
            assertEquals("Commenter", email.lastCommenterName)
            assertEquals("https://example.test/posts/p-1", email.lastPostUrl)
            assertEquals(listOf("author-1"), push.sentUserIds)
        }

    @Test
    fun `a broken dedup store still sends and acks`() =
        runBlocking {
            val email = RecordingEmailUseCase()
            val query =
                FakeUserQueryPort(
                    mapOf(
                        "author-1" to user("author-1", "author@example.test", "Author"),
                        "commenter-1" to user("commenter-1", "commenter@example.test", "Commenter"),
                    ),
                )
            val broken = NotificationDedupPort { error("redis down") }

            val ack = service(query, email, RecordingPushUseCase(), broken).notify(command(postAuthorId = "author-1"))

            assertTrue(ack)
            assertEquals(listOf("author@example.test"), email.sentTo)
        }

    @Test
    fun `self comment is a no-op and acks`() =
        runBlocking {
            val email = RecordingEmailUseCase()
            val push = RecordingPushUseCase()
            val query =
                FakeUserQueryPort(
                    mapOf("author-1" to user("author-1", "author@example.test", "Author")),
                )

            val ack =
                service(query, email, push)
                    .notify(command(postAuthorId = "author-1", commenterId = "author-1"))

            assertTrue(ack)
            assertTrue(email.sentTo.isEmpty())
            assertTrue(push.sentUserIds.isEmpty())
        }

    @Test
    fun `missing recipient is skipped and acked`() =
        runBlocking {
            val email = RecordingEmailUseCase()
            val push = RecordingPushUseCase()
            val query = FakeUserQueryPort() // author-1 not present

            val ack = service(query, email, push).notify(command(postAuthorId = "author-1"))

            assertTrue(ack)
            assertTrue(email.sentTo.isEmpty())
            assertTrue(push.sentUserIds.isEmpty())
        }

    @Test
    fun `a suspended recipient is skipped and acked`() =
        runBlocking {
            val email = RecordingEmailUseCase()
            val push = RecordingPushUseCase()
            val author =
                User.retrieve("author-1", "author@example.test", null, "Author", Instant.now(), emptySet(), suspended = true)

            val ack = service(FakeUserQueryPort(mapOf("author-1" to author)), email, push).notify(command(postAuthorId = "author-1"))

            assertTrue(ack)
            assertTrue(email.sentTo.isEmpty())
            assertTrue(push.sentUserIds.isEmpty())
        }

    @Test
    fun `mail send failure still acks and does not send push`() =
        runBlocking {
            val email = RecordingEmailUseCase(throwOnCommentMail = true)
            val push = RecordingPushUseCase()
            val query =
                FakeUserQueryPort(
                    mapOf(
                        "author-1" to user("author-1", "author@example.test", "Author"),
                        "commenter-1" to user("commenter-1", "commenter@example.test", "Commenter"),
                    ),
                )

            val ack = service(query, email, push).notify(command(postAuthorId = "author-1"))

            assertTrue(ack)
            assertTrue(push.sentUserIds.isEmpty())
        }

    @Test
    fun `push failure is isolated and still acks after mail sent`() =
        runBlocking {
            val email = RecordingEmailUseCase()
            val push = RecordingPushUseCase(throwOnSend = true)
            val query =
                FakeUserQueryPort(
                    mapOf(
                        "author-1" to user("author-1", "author@example.test", "Author"),
                        "commenter-1" to user("commenter-1", "commenter@example.test", "Commenter"),
                    ),
                )

            val ack = service(query, email, push).notify(command(postAuthorId = "author-1"))

            assertTrue(ack)
            assertEquals(listOf("author@example.test"), email.sentTo)
        }

    @Test
    fun `unknown commenter falls back to default name`() =
        runBlocking {
            val email = RecordingEmailUseCase()
            val push = RecordingPushUseCase()
            val query =
                FakeUserQueryPort(
                    // commenter-1 absent, recipient present with null name
                    mapOf("author-1" to user("author-1", "author@example.test", null)),
                )

            val ack = service(query, email, push).notify(command(postAuthorId = "author-1"))

            assertTrue(ack)
            assertEquals(listOf("author@example.test"), email.sentTo)
            assertFalse(email.lastCommenterName.isNullOrBlank())
            assertFalse(email.lastReceiverName.isNullOrBlank())
            assertNull(query.findById("commenter-1"))
        }

    @Test
    fun `an event delivered twice notifies once`() =
        runBlocking {
            val query =
                FakeUserQueryPort(
                    mapOf(
                        "author-1" to user("author-1", "author@example.test", "Author"),
                        "commenter-1" to user("commenter-1", "c@example.test", "C"),
                    ),
                )
            val email = RecordingEmailUseCase()
            val push = RecordingPushUseCase()
            val svc = service(query, email, push)

            assertTrue(svc.notify(command(commenterId = "commenter-1", postAuthorId = "author-1")))
            assertTrue(svc.notify(command(commenterId = "commenter-1", postAuthorId = "author-1")))

            assertEquals(1, email.sentTo.size)
        }
}
