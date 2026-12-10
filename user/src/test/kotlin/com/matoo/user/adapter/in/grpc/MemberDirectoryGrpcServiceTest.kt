package com.matoo.user.adapter.`in`.grpc

import blueprint.user.v1.MemberDirectoryGrpcKt.MemberDirectoryCoroutineStub
import blueprint.user.v1.MemberDirectoryOuterClass.GetMemberRequest
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.application.model.LocalSigninCommand
import com.matoo.user.application.model.LocalSignupCommand
import com.matoo.user.application.model.MemberView
import com.matoo.user.application.model.OAuthSigninCommand
import com.matoo.user.application.model.PasswordChange
import com.matoo.user.application.model.SigninQuery
import com.matoo.user.application.port.`in`.UserUseCase
import io.grpc.ManagedChannel
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class MemberDirectoryGrpcServiceTest {
    /** kim is active; anyone else is unknown or withdrawn; "broken" fails like a database error. */
    private class Users : UserUseCase {
        override suspend fun me(userId: String): MemberView =
            when (userId) {
                "kim" -> MemberView(id = "kim", email = "kim@example.com", nickname = "kim")
                "broken" -> error("db down")
                else -> throw DomainException(ErrorCode.NOT_FOUND)
            }

        override suspend fun signupLocal(command: LocalSignupCommand): MemberView = error("unused")

        override suspend fun signinLocal(command: LocalSigninCommand): SigninQuery? = error("unused")

        override suspend fun signinOAuth(command: OAuthSigninCommand): SigninQuery = error("unused")

        override suspend fun findActive(userId: String): SigninQuery? = error("unused")

        override suspend fun changePassword(
            userId: String,
            current: String,
            new: String,
        ): PasswordChange = error("unused")
    }

    private val name = InProcessServerBuilder.generateName()
    private val server =
        InProcessServerBuilder
            .forName(name)
            .directExecutor()
            .addService(MemberDirectoryGrpcService(Users()))
            .build()
    private lateinit var channel: ManagedChannel

    @BeforeEach
    fun start() {
        server.start()
        channel = InProcessChannelBuilder.forName(name).directExecutor().build()
    }

    @AfterEach
    fun stop() {
        channel.shutdownNow()
        server.shutdownNow()
    }

    private fun ask(id: String) =
        runBlocking {
            MemberDirectoryCoroutineStub(channel).getMember(GetMemberRequest.newBuilder().setUserId(id).build())
        }

    @Test
    fun `an active member is returned`() {
        val member = ask("kim")
        assertEquals("kim", member.userId)
        assertEquals("kim", member.nickname)
    }

    @Test
    fun `an unknown or withdrawn member is NOT_FOUND`() {
        val e = assertFailsWith<StatusException> { ask("gone") }
        assertEquals(Status.Code.NOT_FOUND, e.status.code)
    }

    @Test
    fun `a failure is INTERNAL without its cause`() {
        val e = assertFailsWith<StatusException> { ask("broken") }
        assertEquals(Status.Code.INTERNAL, e.status.code)
        assertNull(e.status.description)
    }
}
