package com.matoo.user

import com.matoo.core.event.EventSerde
import com.matoo.core.storage.ObjectStoragePort
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.testsupport.FakeObjectStorage
import com.matoo.core.testsupport.PostgresTest
import com.matoo.user.adapter.`in`.web.AvatarController
import com.matoo.user.application.model.OAuthSigninCommand
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.application.port.out.UploadedPhotoPort
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.application.service.AvatarApplicationService
import com.matoo.user.application.service.MemberChangeLock
import com.matoo.user.contracts.MemberChangedEvent
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.support.PhotoSamples
import com.matoo.user.support.RecordingSessions
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.reactive.server.WebTestClient
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.sql.DataSource
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** A member's photo through the controller, on the migrated PostgreSQL schema. */
@PostgresTest
class ProfilePhotoTest {
    @Autowired
    lateinit var photos: UploadedPhotoPort

    @Autowired
    lateinit var queries: UserQueryPort

    @Autowired
    lateinit var commands: UserCommandPort

    @Autowired
    lateinit var users: UserUseCase

    @Autowired
    lateinit var tx: TxExecutor

    @Autowired
    lateinit var jdbc: JdbcTemplate

    @Autowired
    lateinit var dataSource: DataSource

    private val store = FakeObjectStorage()
    private val service by lazy { service(store) }
    private val path = "/api/v1/users/me/avatar"

    private fun service(store: ObjectStoragePort) =
        AvatarApplicationService(queries, photos, store, MemberChangeLock(RecordingSessions()), tx)

    private val client by lazy {
        WebTestClient.bindToController(AvatarController(service)).controllerAdvice(GlobalExceptionHandler()).build()
    }

    @BeforeEach
    fun member() {
        jdbc.execute("delete from outbox_events")
        jdbc.execute("delete from user_avatars")
        jdbc.execute("delete from user_identities where user_id = 'photo-kim'")
        jdbc.execute("delete from users where id = 'photo-kim'")
        jdbc.execute(
            "insert into users (id, email, nickname, created_at, updated_at) " +
                "values ('photo-kim', 'photo-kim@example.com', 'kim', now(), now())",
        )
        jdbc.execute(
            "insert into user_identities (id, user_id, provider, provider_uid, provider_picture, created_at) " +
                "values ('photo-id', 'photo-kim', 'google', 'photo-uid', '$GOOGLE', now())",
        )
    }

    private fun put(image: ByteArray) =
        client
            .put()
            .uri(path)
            .header("X-User-Id", "photo-kim")
            .contentType(MediaType.parseMediaType("image/webp"))
            .bodyValue(image)
            .exchange()

    /** The photo in each member snapshot recorded, oldest first. */
    private fun sent(): List<String?> =
        jdbc
            .queryForList("select body from outbox_events order by created_at", String::class.java)
            .map { EventSerde.deserializeEnvelope(checkNotNull(it), MemberChangedEvent::class.java).payload.avatarUrl }

    private fun source() = runBlocking { users.me("photo-kim") }.avatar?.source

    @Test
    fun `an upload takes the place of the provider's photo until it is deleted`() {
        assertEquals("google", source())
        put(PhotoSamples.webp(512))
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$.source")
            .isEqualTo("upload")
        assertEquals("upload", source())
        put(PhotoSamples.jpeg(256, 256)).expectStatus().isOk

        client
            .delete()
            .uri(path)
            .header("X-User-Id", "photo-kim")
            .exchange()
            .expectStatus()
            .isNoContent
        assertEquals("google", source())
        assertEquals(emptyMap(), store.stored)
    }

    @Test
    fun `each change of the photo shown is recorded once with its address`() {
        put(PhotoSamples.webp(512)).expectStatus().isOk
        val upload = photos.shown("photo-kim")
        assertEquals(listOf(upload), sent())
        val kim = checkNotNull(queries.findById("photo-kim"))
        runBlocking { tx.tx { commands.save(kim) } }
        assertEquals(listOf(upload), sent(), "the same photo")

        runBlocking { service.remove("photo-kim") }
        assertEquals(listOf(upload, GOOGLE), sent())
        runBlocking { tx.tx { commands.unlinkIdentity("photo-kim", ProviderKey.GOOGLE) } }
        assertEquals(listOf(upload, GOOGLE, null), sent())
    }

    private fun signIn(picture: String) =
        runBlocking {
            users.signinOAuth(
                OAuthSigninCommand("photo-kim@example.com", ProviderKey.GOOGLE, "photo-uid", "kim", picture, SupportedLocale.KO),
            )
        }

    @Test
    fun `a sign-in records a new provider photo only while it is the one shown`() {
        signIn(GOOGLE)
        assertEquals(emptyList(), sent(), "the same photo")
        signIn(NEW_GOOGLE)
        assertEquals(listOf<String?>(NEW_GOOGLE), sent())
        put(PhotoSamples.webp(512)).expectStatus().isOk
        val upload = photos.shown("photo-kim")
        signIn(GOOGLE)
        assertEquals(listOf(NEW_GOOGLE, upload), sent(), "behind the upload")
    }

    @Test
    fun `a password reset that removes the provider records the member without its photo`() {
        jdbc.execute("update users set password_hash = 'old' where id = 'photo-kim'")
        runBlocking { tx.tx { commands.resetPassword("photo-kim", "old", "new", Instant.now()) } }
        assertEquals(listOf<String?>(null), sent())
    }

    @Test
    fun `a sign-in waits for an upload being removed, so the photo shown last is recorded`() {
        put(PhotoSamples.webp(512)).expectStatus().isOk
        dataSource.connection.use { removal ->
            removal.autoCommit = false
            removal.createStatement().use {
                it.execute("select id from users where id = 'photo-kim' for update")
                it.execute("update user_avatars set ready = false where user_id = 'photo-kim'")
            }
            val signIn = CompletableFuture.runAsync { signIn(NEW_GOOGLE) }
            assertThrows<TimeoutException> { signIn.get(300, TimeUnit.MILLISECONDS) }
            removal.commit()
            signIn.get(10, TimeUnit.SECONDS)
        }
        assertEquals(NEW_GOOGLE, sent().last())
    }

    @Test
    fun `a withdrawn member's snapshot has no photo and a restored one has it again`() {
        runBlocking { tx.tx { commands.deleteById("photo-kim") } }
        runBlocking { tx.tx { commands.restoreWithdrawn("photo-kim", Instant.EPOCH) } }
        assertEquals(listOf(null, GOOGLE), sent())
    }

    @Test
    fun `an image of the wrong size or type is refused`() {
        put(ByteArray(512 * 1024 + 1)).expectStatus().isEqualTo(413)
        put(ByteArray(512 * 1024)).expectStatus().isEqualTo(415)
        put(PhotoSamples.webp(100, 200)).expectStatus().isBadRequest
    }

    @Test
    fun `the photo of a withdrawn member stays until the member is purged`() {
        put(PhotoSamples.webp(512)).expectStatus().isOk
        jdbc.execute("update users set deleted_at = now() where id = 'photo-kim'")
        runBlocking { service.sweep() }
        assertNotNull(photos.find("photo-kim"))

        jdbc.execute("delete from user_identities where user_id = 'photo-kim'")
        jdbc.execute("delete from users where id = 'photo-kim'")
        runBlocking { service.sweep() }
        assertNull(photos.find("photo-kim"))
        assertEquals(emptyMap(), store.stored)
    }

    private companion object {
        const val GOOGLE = "https://lh3.googleusercontent.com/a"
        const val NEW_GOOGLE = "https://lh3.googleusercontent.com/b"
    }
}
