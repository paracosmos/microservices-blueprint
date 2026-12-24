package com.matoo.core.storage

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.testsupport.FakeObjectStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GuardedObjectStorageTest {
    private val calls =
        listOf<suspend (ObjectStoragePort) -> Unit>(
            { it.put("k", "image/webp", ByteArray(1)) },
            { it.delete("k") },
            { it.readHead("k", 1) },
            { it.signUpload("k", "image/png", 1) },
        )

    @Test
    fun `a store that is off is never called`() =
        runBlocking {
            val store = FakeObjectStorage()
            for (call in calls) {
                val e = assertFailsWith<DomainException> { call(GuardedObjectStorage(store, enabled = false)) }
                assertEquals(ErrorCode.SERVICE_UNAVAILABLE, e.errorCode)
            }
            assertEquals(emptyList(), store.deleted)
            assertTrue(store.stored.isEmpty())
        }

    @Test
    fun `a failure is SERVICE_UNAVAILABLE, a cancelled call stays cancelled`() =
        runBlocking {
            for (call in calls) {
                val e = assertFailsWith<DomainException> { call(GuardedObjectStorage(FakeObjectStorage(IOException("down")), true)) }
                assertEquals(ErrorCode.SERVICE_UNAVAILABLE, e.errorCode)
                assertFailsWith<CancellationException> { call(GuardedObjectStorage(FakeObjectStorage(CancellationException()), true)) }
            }
        }
}
