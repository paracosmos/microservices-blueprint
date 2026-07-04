package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.user.application.model.CommentNotificationCommand
import com.matoo.user.application.model.PushSubscribeCommand
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.`in`.PushUseCase
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.notification.EmailMessage
import com.matoo.user.domain.model.user.User
import com.matoo.user.infrastructure.config.notification.NotificationProperties
import com.matoo.user.support.NoopTxExecutor
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * CommentNotificationApplicationService 단위 테스트(인프라 없음, fake 포트).
 *
 * ack 정책 검증이 핵심: 리스너에 재클레임 기구가 없어 false 는 PEL 누수이므로, 처리 불가(구 이벤트,
 * 수신자 미존재)·발송 실패도 모두 ack(true)여야 한다. 자기 댓글은 발송 없이 정상 no-op(ack true).
 */
class CommentNotificationApplicationServiceTest {
    private class FakeUserQueryPort(
        private val users: Map<String, User> = emptyMap(),
    ) : UserQueryPort {
        override fun findById(id: IdType): User? = users[id]

        override fun findByEmail(email: String): User? = users.values.firstOrNull { it.email == email }

        override fun existsByEmail(email: String): Boolean = users.values.any { it.email == email }

        override fun restoreByUserId(userId: IdType): Int = 0

        override fun findDeletedUserIdByEmail(email: String): String? = null
    }

    private class RecordingEmailUseCase(
        private val throwOnCommentMail: Boolean = false,
    ) : EmailUseCase {
        val sentTo = mutableListOf<String>()
        var lastReceiverName: String? = null
        var lastCommenterName: String? = null
        var lastPostTitle: String? = null
        var lastPostUrl: String? = null

        override suspend fun send(message: EmailMessage) = Unit

        override suspend fun sendAccountRecoveryMail(
            to: String,
            code: String,
        ) = Unit

        override suspend fun sendCommentNotificationMail(
            to: String,
            receiverName: String,
            postTitle: String,
            commenterName: String,
            commentContent: String,
            postUrl: String,
        ) {
            if (throwOnCommentMail) error("smtp down")
            sentTo.add(to)
            lastReceiverName = receiverName
            lastCommenterName = commenterName
            lastPostTitle = postTitle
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
        ) {
            if (throwOnSend) error("push down")
            sentUserIds.add(userId)
        }
    }

    private val properties = NotificationProperties(postUrlBase = "https://example.test")

    private fun user(
        id: String,
        email: String,
        name: String?,
    ): User = User.create(userId = id, email = email, name = name)

    private fun service(
        query: UserQueryPort,
        email: EmailUseCase,
        push: PushUseCase,
    ) = CommentNotificationApplicationService(
        userQueryPort = query,
        emailUseCase = email,
        pushUseCase = push,
        txExecutor = NoopTxExecutor(),
        notificationProperties = properties,
    )

    private fun command(
        postAuthorId: String?,
        commenterId: String = "commenter-1",
        postTitle: String? = "제목",
        content: String? = "댓글 내용",
    ) = CommentNotificationCommand(
        commentId = "c-1",
        postId = "p-1",
        commenterId = commenterId,
        postAuthorId = postAuthorId,
        postTitle = postTitle,
        content = content,
    )

    @Test
    fun `happy path sends mail and push and acks`() =
        runBlocking {
            val email = RecordingEmailUseCase()
            val push = RecordingPushUseCase()
            val query =
                FakeUserQueryPort(
                    mapOf(
                        "author-1" to user("author-1", "author@example.test", "글쓴이"),
                        "commenter-1" to user("commenter-1", "commenter@example.test", "댓글러"),
                    ),
                )

            val ack = service(query, email, push).notify(command(postAuthorId = "author-1"))

            assertTrue(ack)
            assertEquals(listOf("author@example.test"), email.sentTo)
            assertEquals("글쓴이", email.lastReceiverName)
            assertEquals("댓글러", email.lastCommenterName)
            assertEquals("제목", email.lastPostTitle)
            assertEquals("https://example.test/posts/p-1", email.lastPostUrl)
            assertEquals(listOf("author-1"), push.sentUserIds)
        }

    @Test
    fun `self comment is a no-op and acks`() =
        runBlocking {
            val email = RecordingEmailUseCase()
            val push = RecordingPushUseCase()
            val query =
                FakeUserQueryPort(
                    mapOf("author-1" to user("author-1", "author@example.test", "글쓴이")),
                )

            val ack =
                service(query, email, push)
                    .notify(command(postAuthorId = "author-1", commenterId = "author-1"))

            assertTrue(ack)
            assertTrue(email.sentTo.isEmpty())
            assertTrue(push.sentUserIds.isEmpty())
        }

    @Test
    fun `legacy event without postAuthorId is skipped and acked`() =
        runBlocking {
            val email = RecordingEmailUseCase()
            val push = RecordingPushUseCase()
            val query = FakeUserQueryPort()

            val ack = service(query, email, push).notify(command(postAuthorId = null))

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
    fun `mail send failure still acks and does not send push`() =
        runBlocking {
            val email = RecordingEmailUseCase(throwOnCommentMail = true)
            val push = RecordingPushUseCase()
            val query =
                FakeUserQueryPort(
                    mapOf(
                        "author-1" to user("author-1", "author@example.test", "글쓴이"),
                        "commenter-1" to user("commenter-1", "commenter@example.test", "댓글러"),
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
                        "author-1" to user("author-1", "author@example.test", "글쓴이"),
                        "commenter-1" to user("commenter-1", "commenter@example.test", "댓글러"),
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
}
