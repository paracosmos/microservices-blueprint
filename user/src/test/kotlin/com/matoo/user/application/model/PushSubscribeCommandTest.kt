package com.matoo.user.application.model

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The SSRF allow-list and key checks shared with the Rust service. */
class PushSubscribeCommandTest {
    private val p256dh = "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4"
    private val auth = "BTBZMqHH6r4Tts7J_aSIgg"

    @Test
    fun `only https urls of known push services are accepted`() {
        listOf(
            "https://fcm.googleapis.com/fcm/send/abc",
            "https://updates.push.services.mozilla.com/wpush/v2/abc",
            "https://wns2-par02p.notify.windows.com/w/?token=abc",
            "https://web.push.apple.com/abc",
            "https://fcm.googleapis.com:443/fcm/send/abc",
        ).forEach { assertTrue(PushSubscribeCommand.isPushService(it), it) }
        listOf(
            "http://fcm.googleapis.com/fcm/send/abc",
            "https://fcm.googleapis.com.evil.example/abc",
            "https://evilfcm.googleapis.com/abc",
            "https://notify.windows.com/abc",
            "https://evilnotify.windows.com/abc",
            "https://user@fcm.googleapis.com/abc",
            "https://fcm.googleapis.com:8443/abc",
            "https://127.0.0.1/abc",
            "https://[::1]/abc",
            "https://fcm.googleapis.com/fcm/send/a\tb",
            "https://fcm.googleapis.com./abc",
            "not a url",
            "https://fcm.googleapis.com/" + "a".repeat(PushSubscribeCommand.MAX_ENDPOINT_LENGTH),
        ).forEach { assertFalse(PushSubscribeCommand.isPushService(it), it) }
    }

    @Test
    fun `keys must have the p256 and auth sizes`() {
        val command = PushSubscribeCommand.of(" https://fcm.googleapis.com/fcm/send/abc ", "$p256dh=", "$auth==")
        assertEquals(PushSubscribeCommand("https://fcm.googleapis.com/fcm/send/abc", p256dh, auth), command)
        listOf(auth to auth, p256dh to p256dh, "!!" to auth, p256dh to "").forEach { (p, a) ->
            val e = assertThrows<DomainException> { PushSubscribeCommand.of("https://fcm.googleapis.com/x", p, a) }
            assertEquals(ErrorCode.BAD_REQUEST, e.errorCode)
        }
        assertThrows<DomainException> { PushSubscribeCommand.of("https://127.0.0.1/x", p256dh, auth) }
    }
}
