package com.matoo.board.adapter.out.storage

import com.matoo.board.application.port.out.file.FileStoragePort
import com.matoo.board.testsupport.FakeFileStorage
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GuardedFileStorageTest {
    private val calls =
        listOf<suspend (FileStoragePort) -> Unit>(
            { it.delete("k") },
            { it.readHead("k", 1) },
            { it.signUpload("k", "image/png", 1) },
        )

    @Test
    fun `a store that is off is never called`() =
        runBlocking {
            val store = FakeFileStorage()
            for (call in calls) {
                val e = assertFailsWith<DomainException> { call(GuardedFileStorage(store, enabled = false)) }
                assertEquals(ErrorCode.SERVICE_UNAVAILABLE, e.errorCode)
            }
            assertEquals(emptyList(), store.deleted)
        }

    @Test
    fun `a failure is SERVICE_UNAVAILABLE, a cancelled call stays cancelled`() =
        runBlocking {
            for (call in calls) {
                val e = assertFailsWith<DomainException> { call(GuardedFileStorage(FakeFileStorage(IOException("down")), true)) }
                assertEquals(ErrorCode.SERVICE_UNAVAILABLE, e.errorCode)
                assertFailsWith<CancellationException> { call(GuardedFileStorage(FakeFileStorage(CancellationException()), true)) }
            }
        }
}
