package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.out.RecoveryCodeStorePort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.notification.EmailMessage
import com.matoo.user.domain.model.recovery.RecoveryCode
import com.matoo.user.domain.model.user.User
import com.matoo.user.infrastructure.config.recovery.RecoveryProperties
import com.matoo.user.support.NoopTxExecutor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * AccountRecoveryApplicationService 단위 테스트(인프라 없음, fake 포트).
 *
 * 핵심 검증:
 * - 요청은 탈퇴 계정에만 코드 발급/발송하고, 미존재/활성 계정엔 균일 no-op(계정 열거 방지).
 * - 제출은 만료/오코드/시도초과/정상 각 경로를 처리하며, 모든 실패는 동일 DomainException(BAD_REQUEST).
 * - 정상 제출은 restoreByUserId + invalidate(일회성 소모), 시도 초과는 invalidate 후 실패.
 */
class AccountRecoveryApplicationServiceTest {
    private class FakeUserQueryPort(
        private val deletedByEmail: Map<String, IdType> = emptyMap(),
    ) : UserQueryPort {
        val restored = mutableListOf<IdType>()

        override fun findById(id: IdType): User? = null

        override fun findByEmail(email: String): User? = null

        override fun existsByEmail(email: String): Boolean = false

        override fun findDeletedUserIdByEmail(email: String): IdType? = deletedByEmail[email]

        override fun restoreByUserId(userId: IdType): Int {
            restored.add(userId)
            return 1
        }
    }

    private class FakeRecoveryCodeStore(
        private var storedHash: String? = null,
        private val throwOnIssue: Boolean = false,
    ) : RecoveryCodeStorePort {
        val issued = mutableListOf<Pair<String, String>>()
        var attempts = 0L
        val invalidated = mutableListOf<String>()

        override suspend fun issue(
            email: String,
            codeHash: String,
        ) {
            if (throwOnIssue) error("redis down")
            issued.add(email to codeHash)
            storedHash = codeHash
            attempts = 0
        }

        override suspend fun find(email: String): String? = storedHash

        override suspend fun incrementAttempts(email: String): Long = ++attempts

        override suspend fun invalidate(email: String) {
            invalidated.add(email)
            storedHash = null
        }
    }

    private class RecordingEmailUseCase(
        private val throwOnRecoveryMail: Boolean = false,
    ) : EmailUseCase {
        val sent = mutableListOf<Pair<String, String>>()

        override suspend fun send(message: EmailMessage) = Unit

        override suspend fun sendCommentNotificationMail(
            to: String,
            receiverName: String,
            postTitle: String,
            commenterName: String,
            commentContent: String,
            postUrl: String,
        ) = Unit

        override suspend fun sendAccountRecoveryMail(
            to: String,
            code: String,
        ) {
            if (throwOnRecoveryMail) error("smtp down")
            sent.add(to to code)
        }
    }

    private val properties = RecoveryProperties(codeLength = 8, ttlSeconds = 600, maxAttempts = 5)

    private fun service(
        query: UserQueryPort,
        store: RecoveryCodeStorePort,
        email: EmailUseCase,
    ) = AccountRecoveryApplicationService(
        userQueryPort = query,
        recoveryCodeStorePort = store,
        emailUseCase = email,
        txExecutor = NoopTxExecutor(),
        recoveryProperties = properties,
        // Unconfined: fire-and-forget 발급/발송 분기가 테스트에서 동기적으로 완료되게 한다
        // (fake 포트는 실제 suspension 이 없어 launch 블록이 즉시 끝난다).
        recoveryScope = CoroutineScope(Dispatchers.Unconfined),
    )

    // ---- requestRecovery ----

    @Test
    fun `request issues a code and sends mail when a deleted account exists`() =
        runBlocking {
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            val store = FakeRecoveryCodeStore()
            val email = RecordingEmailUseCase()

            service(query, store, email).requestRecovery("gone@example.test")

            assertEquals(1, store.issued.size, "a code must be issued for a deleted account")
            assertEquals(1, email.sent.size, "a recovery mail must be sent")
            assertEquals("gone@example.test", email.sent.single().first)
            // 발급된 코드 원문이 메일로 나가고, 저장은 그 해시여야 한다.
            val (_, storedHash) = store.issued.single()
            val sentCode = email.sent.single().second
            assertEquals(storedHash, RecoveryCode.hash(sentCode))
        }

    @Test
    fun `request is a uniform no-op for an unknown or active account`() =
        runBlocking {
            val query = FakeUserQueryPort() // 탈퇴 계정 없음(미존재/활성 동일)
            val store = FakeRecoveryCodeStore()
            val email = RecordingEmailUseCase()

            service(query, store, email).requestRecovery("active@example.test")

            assertTrue(store.issued.isEmpty(), "no code for a non-deleted account")
            assertTrue(email.sent.isEmpty(), "no mail — enumeration prevention")
        }

    @Test
    fun `request stays uniform even when mail sending fails`() =
        runBlocking {
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            val store = FakeRecoveryCodeStore()
            val email = RecordingEmailUseCase(throwOnRecoveryMail = true)

            // 발송 실패해도 예외를 밖으로 던지지 않는다(균일 응답 유지).
            service(query, store, email).requestRecovery("gone@example.test")

            assertEquals(1, store.issued.size)
        }

    // ---- confirmRecovery ----

    @Test
    fun `confirm restores the account and consumes the code on a valid submission`() =
        runBlocking {
            val validCode = "ABCD1234"
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            val store = FakeRecoveryCodeStore(storedHash = RecoveryCode.hash(validCode))
            val email = RecordingEmailUseCase()

            service(query, store, email).confirmRecovery("gone@example.test", validCode)

            assertEquals(listOf("user-gone"), query.restored, "the account must be restored")
            assertEquals(listOf("gone@example.test"), store.invalidated, "code must be consumed once")
        }

    @Test
    fun `confirm normalizes case and whitespace before matching`() =
        runBlocking {
            val validCode = "ABCD1234"
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            val store = FakeRecoveryCodeStore(storedHash = RecoveryCode.hash(validCode))
            val email = RecordingEmailUseCase()

            // 사용자가 소문자/공백을 섞어 제출해도 정규화 후 일치해야 한다.
            service(query, store, email).confirmRecovery("gone@example.test", "  abcd1234  ")

            assertEquals(listOf("user-gone"), query.restored)
        }

    @Test
    fun `confirm fails uniformly when no code was issued or it expired`() =
        runBlocking {
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            val store = FakeRecoveryCodeStore(storedHash = null) // find -> null
            val email = RecordingEmailUseCase()

            val ex =
                assertFailsWith<DomainException> {
                    service(query, store, email).confirmRecovery("gone@example.test", "ANYCODE1")
                }

            assertEquals(ErrorCode.BAD_REQUEST, ex.errorCode)
            assertTrue(query.restored.isEmpty(), "no restore on expired/missing code")
        }

    @Test
    fun `confirm fails and consumes an attempt on a wrong code`() =
        runBlocking {
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            val store = FakeRecoveryCodeStore(storedHash = RecoveryCode.hash("ABCD1234"))
            val email = RecordingEmailUseCase()

            val ex =
                assertFailsWith<DomainException> {
                    service(query, store, email).confirmRecovery("gone@example.test", "WRONG567")
                }

            assertEquals(ErrorCode.BAD_REQUEST, ex.errorCode)
            assertEquals(1, store.attempts, "a wrong attempt must be counted")
            assertTrue(query.restored.isEmpty(), "wrong code must not restore")
            assertTrue(store.invalidated.isEmpty(), "a single wrong attempt must not invalidate")
        }

    @Test
    fun `confirm invalidates the code and fails once attempts exceed the max`() =
        runBlocking {
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            // 이미 최대치(5)까지 시도된 상태 — 다음 시도는 6이 되어 초과.
            val store = FakeRecoveryCodeStore(storedHash = RecoveryCode.hash("ABCD1234"))
            store.attempts = 5
            val email = RecordingEmailUseCase()

            val ex =
                assertFailsWith<DomainException> {
                    // 코드가 맞더라도 시도 초과면 무효화 후 실패해야 한다.
                    service(query, store, email).confirmRecovery("gone@example.test", "ABCD1234")
                }

            assertEquals(ErrorCode.BAD_REQUEST, ex.errorCode)
            assertEquals(listOf("gone@example.test"), store.invalidated, "code must be invalidated on attempt overflow")
            assertTrue(query.restored.isEmpty(), "no restore after attempt overflow")
        }

    @Test
    fun `all confirm failures use the same BAD_REQUEST message to prevent enumeration`() =
        runBlocking {
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))

            // 만료(find null)
            val expiredEx =
                assertFailsWith<DomainException> {
                    service(query, FakeRecoveryCodeStore(storedHash = null), RecordingEmailUseCase())
                        .confirmRecovery("gone@example.test", "ANYCODE1")
                }
            // 오코드
            val wrongEx =
                assertFailsWith<DomainException> {
                    service(query, FakeRecoveryCodeStore(storedHash = RecoveryCode.hash("ABCD1234")), RecordingEmailUseCase())
                        .confirmRecovery("gone@example.test", "WRONG567")
                }

            assertEquals(expiredEx.errorCode, wrongEx.errorCode)
            assertEquals(expiredEx.message, wrongEx.message, "failure messages must be indistinguishable")
        }
}
