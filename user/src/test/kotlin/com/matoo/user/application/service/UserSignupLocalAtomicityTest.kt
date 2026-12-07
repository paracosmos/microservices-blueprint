package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.model.LocalSignupCommand
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.provider.Provider
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.user.User
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.security.crypto.password.PasswordEncoder
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * signupLocal 원자화(단일 tx) 검증 — 계획서 2.4 / 2.6, 5장.
 *
 * check-then-act(findByEmail + save)가 하나의 tx 블록 안에서 조회→저장 순으로 함께 실행되는지,
 * 저장 실패 시 예외가 삼켜지지 않고 tx 블록 밖으로 전파되는지, DataIntegrityViolationException 은
 * tx 밖 catch 에서 별도 readTx(existsByEmail)로 처리되는지를 계약 수준에서 결정론적으로 검증한다.
 *
 * 인프라 없이: fake 포트 + tx/readTx 진입·종료와 포트 호출을 단일 이벤트 로그로 기록하는
 * RecordingTxExecutor 로 "한 블록 안에서 함께 실행"을 이벤트 순서로 증명한다.
 */
class UserSignupLocalAtomicityTest {
    /** tx/readTx 호출 횟수와 진입·종료를 기록하되, 블록은 동기 실행한다(no-op 경계). */
    private class RecordingTxExecutor(
        private val events: MutableList<String>,
    ) : TxExecutor {
        var txCount = 0
        var readTxCount = 0

        override suspend fun <T> tx(block: () -> T): T {
            txCount++
            events.add("tx{")
            try {
                return block()
            } finally {
                events.add("}tx")
            }
        }

        override suspend fun <T> readTx(block: () -> T): T {
            readTxCount++
            events.add("readTx{")
            try {
                return block()
            } finally {
                events.add("}readTx")
            }
        }
    }

    private class FakePasswordEncoder : PasswordEncoder {
        override fun encode(rawPassword: CharSequence?): String = "enc:$rawPassword"

        override fun matches(
            rawPassword: CharSequence?,
            encodedPassword: String?,
        ): Boolean = encodedPassword == "enc:$rawPassword"
    }

    /** 포트 호출을 events 에 기록하는 fake. onSave 로 save 시 예외를 주입할 수 있다. */
    private class FakePorts(
        private val events: MutableList<String>,
        private val existing: User? = null,
        private val existsByEmailResult: Boolean = false,
        private val onSave: (() -> Unit)? = null,
    ) : UserQueryPort,
        UserCommandPort {
        val saved = mutableListOf<User>()

        override fun findByEmail(email: String): User? {
            events.add("findByEmail")
            return existing?.takeIf { it.email == email }
        }

        override fun findById(id: IdType): User? = null

        override fun existsByEmail(email: String): Boolean {
            events.add("existsByEmail")
            return existsByEmailResult
        }

        override fun restoreByUserId(userId: IdType): Int = 0

        override fun findDeletedUserIdByEmail(email: String): IdType? = null

        override fun save(data: User): User {
            events.add("save")
            onSave?.invoke()
            return data.also { saved.add(it) }
        }

        override fun deleteById(id: IdType) {}
    }

    private fun command(email: String = "fresh@example.com") = LocalSignupCommand(email = email, password = "secret12!", name = "kim")

    private fun existingLocalUser(email: String) =
        User.retrieve(
            userId = "u-existing",
            email = email,
            password = "enc:ORIGINAL",
            name = null,
            createdAt = Instant.now(),
            providers = setOf(Provider(providerId = "p-1", providerKey = ProviderKey.LOCAL, providerUid = "u-existing")),
        )

    @Test
    fun `signupLocal runs findByEmail and save inside a single write tx in order`() {
        val events = mutableListOf<String>()
        val tx = RecordingTxExecutor(events)
        val ports = FakePorts(events)
        val service = UserApplicationService(ports, ports, FakePasswordEncoder(), tx)

        val ok = runBlocking { service.signupLocal(command()) }

        assertTrue(ok)
        assertEquals(1, tx.txCount, "check-then-act must open exactly one write tx")
        assertEquals(0, tx.readTxCount, "happy path opens no read tx")
        // 조회와 저장이 같은 tx 블록 안에서, 조회 후 저장 순으로 실행돼야 한다(원자성 경계).
        assertEquals(listOf("tx{", "findByEmail", "save", "}tx"), events)
        assertEquals(1, ports.saved.size)
    }

    @Test
    fun `signupLocal rejects an existing email inside the tx block without saving`() {
        val events = mutableListOf<String>()
        val tx = RecordingTxExecutor(events)
        val ports = FakePorts(events, existing = existingLocalUser("taken@example.com"))
        val service = UserApplicationService(ports, ports, FakePasswordEncoder(), tx)

        val ex =
            assertFailsWith<DomainException> {
                runBlocking { service.signupLocal(command(email = "taken@example.com")) }
            }

        assertEquals(ErrorCode.CONFLICT, ex.errorCode)
        assertEquals(1, tx.txCount)
        // 충돌은 tx 블록 안에서 findByEmail 직후 발생하고 save 는 실행되지 않는다(부분 커밋 없음).
        assertEquals(listOf("tx{", "findByEmail", "}tx"), events)
        assertTrue(ports.saved.isEmpty())
    }

    @Test
    fun `signupLocal propagates a generic save failure out of the tx block`() {
        val events = mutableListOf<String>()
        val tx = RecordingTxExecutor(events)
        val ports = FakePorts(events, onSave = { throw IllegalStateException("db down") })
        val service = UserApplicationService(ports, ports, FakePasswordEncoder(), tx)

        val thrown =
            assertFailsWith<IllegalStateException> {
                runBlocking { service.signupLocal(command()) }
            }

        assertEquals("db down", thrown.message)
        assertEquals(1, tx.txCount)
        assertEquals(0, tx.readTxCount, "a generic failure must not trigger the recovery readTx")
        // 예외가 삼켜지지 않고 tx 블록을 빠져나온다(finally 로 }tx 기록 → 실제 구현에선 롤백 트리거).
        assertEquals(listOf("tx{", "findByEmail", "save", "}tx"), events)
    }

    @Test
    fun `signupLocal maps a unique-violation on save to CONFLICT via a separate readTx`() {
        val events = mutableListOf<String>()
        val tx = RecordingTxExecutor(events)
        // race: 다른 tx 가 먼저 커밋 → flush-at-commit 로 unique 위반. 재조회 existsByEmail=true 면 CONFLICT.
        val ports =
            FakePorts(
                events,
                existsByEmailResult = true,
                onSave = { throw DataIntegrityViolationException("unique violation") },
            )
        val service = UserApplicationService(ports, ports, FakePasswordEncoder(), tx)

        val ex =
            assertFailsWith<DomainException> {
                runBlocking { service.signupLocal(command()) }
            }

        assertEquals(ErrorCode.CONFLICT, ex.errorCode)
        assertTrue(ex.message?.contains("ACCOUNT_RECOVERY_REQUIRED") == true)
        assertEquals(1, tx.txCount)
        assertEquals(1, tx.readTxCount)
        // 변환은 tx 밖 catch 에서, 재조회는 롤백된 세션과 무관한 별도 readTx 로 수행된다(계획서 2.6).
        assertEquals(
            listOf("tx{", "findByEmail", "save", "}tx", "readTx{", "existsByEmail", "}readTx"),
            events,
        )
    }

    @Test
    fun `signupLocal rethrows the unique-violation when the email is not actually present`() {
        val events = mutableListOf<String>()
        val tx = RecordingTxExecutor(events)
        // 위반은 났지만 재조회 시 존재하지 않으면(다른 제약 등) 원래 예외를 그대로 던진다.
        val ports =
            FakePorts(
                events,
                existsByEmailResult = false,
                onSave = { throw DataIntegrityViolationException("some other violation") },
            )
        val service = UserApplicationService(ports, ports, FakePasswordEncoder(), tx)

        assertFailsWith<DataIntegrityViolationException> {
            runBlocking { service.signupLocal(command()) }
        }
        assertEquals(1, tx.txCount)
        assertEquals(1, tx.readTxCount)
    }
}
