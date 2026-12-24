package com.matoo.user.application.service

import com.matoo.core.storage.ObjectStoragePort
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.testsupport.FakeObjectStorage
import com.matoo.user.application.model.AvatarView
import com.matoo.user.application.port.out.SessionPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.user.User
import com.matoo.user.support.FakeUploadedPhotos
import com.matoo.user.support.NoopTxExecutor
import com.matoo.user.support.PhotoSamples
import com.matoo.user.support.RecordingSessions
import kotlinx.coroutines.runBlocking
import java.lang.reflect.Proxy
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AvatarApplicationServiceTest {
    private val photos = FakeUploadedPhotos(purged = setOf("gone-1", "gone-2"))
    private val store = FakeObjectStorage()
    private val webp = PhotoSamples.webp(512)

    /** Knows an active and a suspended member. */
    private val users =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(UserQueryPort::class.java)) { _, method, args ->
            check(method.name == "findById") { "unexpected call: ${method.name}" }
            val id = args[0] as String
            if (id == "nobody") {
                null
            } else {
                User.retrieve(id, "$id@example.com", null, id, Instant.EPOCH, emptySet(), suspended = id == "suspended")
            }
        } as UserQueryPort

    private fun service(
        store: ObjectStoragePort = this.store,
        sessions: SessionPort = RecordingSessions(),
    ) = AvatarApplicationService(users, photos, store, MemberChangeLock(sessions), NoopTxExecutor())

    private fun refused(
        code: ErrorCode,
        call: suspend () -> Unit,
    ) = assertEquals(code, assertFailsWith<DomainException> { runBlocking { call() } }.errorCode)

    @Test
    fun `a new photo replaces the file under the same key and a new address`() =
        runBlocking {
            val first = service().upload("kim", webp)
            val key = store.stored.keys.single()
            assertTrue(Regex("avatars/[0-9a-f-]{36}").matches(key))
            assertTrue(first.url.startsWith("https://files.example/$key?v="))
            assertEquals(AvatarView.UPLOAD, first.source)
            assertEquals(first.url, photos.shown("kim"))

            service().upload("kim", PhotoSamples.jpeg(256, 256))
            assertEquals("image/jpeg", store.stored.getValue(key).first)
            assertEquals(1, store.stored.size)
        }

    @Test
    fun `a failed upload is not shown and is taken up again`() {
        store.failure = DomainException(ErrorCode.SERVICE_UNAVAILABLE, "down")
        refused(ErrorCode.SERVICE_UNAVAILABLE) { service().upload("kim", webp) }
        assertNull(photos.shown("kim"))
        val key = store.stored.keys.single()

        store.failure = null
        runBlocking { service().upload("kim", webp) }
        assertEquals(setOf(key), store.stored.keys)
        assertNotNull(photos.shown("kim"))
    }

    @Test
    fun `who may not change the photo is refused before anything is stored`() {
        refused(ErrorCode.NOT_FOUND) { service().upload("nobody", webp) }
        refused(ErrorCode.FORBIDDEN) { service().upload("suspended", webp) }
        refused(ErrorCode.FORBIDDEN) { service().remove("suspended") }
        refused(ErrorCode.BAD_REQUEST) { service().upload("kim", PhotoSamples.webp(513)) }
        val held =
            object : SessionPort by RecordingSessions() {
                override suspend fun lock(memberId: String): String? = null
            }
        refused(ErrorCode.CONFLICT) { service(sessions = held).upload("kim", webp) }
        val off =
            object : ObjectStoragePort by store {
                override val enabled = false
            }
        refused(ErrorCode.SERVICE_UNAVAILABLE) { service(off).upload("kim", webp) }
        assertTrue(photos.rows.isEmpty() && store.stored.isEmpty())
        // Nothing to remove needs no storage.
        runBlocking { service(off).remove("kim") }
    }

    @Test
    fun `removing hides the photo first and forgets it once the file is gone`() {
        runBlocking { service().upload("kim", webp) }
        store.failure = DomainException(ErrorCode.SERVICE_UNAVAILABLE, "down")
        refused(ErrorCode.SERVICE_UNAVAILABLE) { service().remove("kim") }
        assertNull(photos.shown("kim"))
        assertNotNull(photos.find("kim"))

        store.failure = null
        runBlocking { service().remove("kim") }
        assertTrue(photos.rows.isEmpty() && store.stored.isEmpty())
    }

    @Test
    fun `a sweep deletes the files of purged members and keeps what fails for the next one`() =
        runBlocking {
            listOf("gone-1", "gone-2", "kim").forEach { service().upload(it, webp) }
            store.failure = DomainException(ErrorCode.SERVICE_UNAVAILABLE, "down")
            service().sweep()
            assertEquals(3, photos.rows.size)

            store.failure = null
            service().sweep()
            assertEquals(setOf("kim"), photos.rows.keys)
            assertEquals(1, store.stored.size)
        }
}
