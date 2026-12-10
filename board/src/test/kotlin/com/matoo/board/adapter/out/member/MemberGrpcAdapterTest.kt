package com.matoo.board.adapter.out.member

import blueprint.user.v1.MemberDirectoryGrpcKt.MemberDirectoryCoroutineImplBase
import blueprint.user.v1.MemberDirectoryGrpcKt.MemberDirectoryCoroutineStub
import blueprint.user.v1.MemberDirectoryOuterClass.GetMemberRequest
import blueprint.user.v1.MemberDirectoryOuterClass.Member
import com.matoo.board.infrastructure.config.MemberClientConfig
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MemberGrpcAdapterTest {
    /** kim is active, "gone" is withdrawn, anything else makes user fail. */
    private class Directory : MemberDirectoryCoroutineImplBase() {
        override suspend fun getMember(request: GetMemberRequest): Member =
            when (request.userId) {
                "kim" -> {
                    Member
                        .newBuilder()
                        .setUserId("kim")
                        .setNickname("kim")
                        .build()
                }

                "gone" -> {
                    throw StatusException(Status.NOT_FOUND)
                }

                else -> {
                    throw StatusException(Status.UNAVAILABLE)
                }
            }
    }

    private val name = InProcessServerBuilder.generateName()
    private val server =
        InProcessServerBuilder
            .forName(name)
            .directExecutor()
            .addService(Directory())
            .build()
    private lateinit var channel: ManagedChannel
    private lateinit var adapter: MemberGrpcAdapter

    @BeforeEach
    fun start() {
        server.start()
        channel = InProcessChannelBuilder.forName(name).directExecutor().build()
        adapter = MemberGrpcAdapter(MemberDirectoryCoroutineStub(channel))
    }

    @AfterEach
    fun stop() {
        channel.shutdownNow()
        server.shutdownNow()
    }

    @Test
    fun `an active member may write and a withdrawn one may not`() {
        runBlocking {
            assertTrue(adapter.isActive("kim"))
            assertFalse(adapter.isActive("gone"))
        }
    }

    @Test
    fun `any other answer is SERVICE_UNAVAILABLE`() {
        val e = assertFailsWith<DomainException> { runBlocking { adapter.isActive("other") } }
        assertEquals(ErrorCode.SERVICE_UNAVAILABLE, e.errorCode)
    }

    @Test
    fun `the shared http URL becomes a host and port target`() {
        assertEquals("user:50051", MemberClientConfig.target("http://user:50051"))
        assertEquals("matoo-user.flycast:50051", MemberClientConfig.target("http://matoo-user.flycast:50051"))
        assertFailsWith<IllegalArgumentException> { MemberClientConfig.target("user:50051") }
        assertFailsWith<IllegalArgumentException> { MemberClientConfig.target("https://user") }
    }
}
