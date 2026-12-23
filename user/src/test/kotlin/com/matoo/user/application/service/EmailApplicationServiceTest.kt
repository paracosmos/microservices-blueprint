package com.matoo.user.application.service

import com.matoo.user.adapter.out.template.ThymeleafTemplateRenderer
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.notification.EmailMessage
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.thymeleaf.spring6.SpringTemplateEngine
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Every kind of mail in every language, with the real templates. */
class EmailApplicationServiceTest {
    private val sent = mutableListOf<EmailMessage>()
    private val engine =
        SpringTemplateEngine().apply {
            setTemplateResolver(
                ClassLoaderTemplateResolver().apply {
                    prefix = "templates/"
                    suffix = ".html"
                    characterEncoding = "UTF-8"
                },
            )
        }
    private val service = EmailApplicationService({ sent += it }, ThymeleafTemplateRenderer(engine))

    private val link = "https://web.example/verify-email#token=AB-12_x"

    /** Sends one kind of mail; the second value is what its body must hold. */
    private val kinds: List<Pair<suspend EmailUseCase.(SupportedLocale) -> Unit, List<String>>> =
        listOf(
            Pair({ sendAccountRecoveryMail(TO, it, "AB12") }, listOf(">AB12</span>")),
            Pair({ sendPasswordResetMail(TO, it, "AB12") }, listOf(">AB12</span>")),
            Pair({ sendLocalLinkCodeMail(TO, it, "AB12") }, listOf(">AB12</span>")),
            Pair({ sendPasswordChangedMail(TO, it) }, emptyList()),
            Pair({ sendLocalLinkedMail(TO, it) }, emptyList()),
            Pair({ sendEmailVerificationMail(TO, it, link) }, listOf("href=\"$link\"")),
            Pair(
                { sendCommentNotificationMail(TO, it, "<b>kim</b>", "lee & park", "https://web.example/posts/1") },
                listOf("<b>&lt;b&gt;kim&lt;/b&gt;</b>", "lee &amp; park", "href=\"https://web.example/posts/1\""),
            ),
        )

    @Test
    fun `every mail is written in its language with its values`() =
        runBlocking {
            for (locale in SupportedLocale.entries) {
                val korean = locale == SupportedLocale.KO
                for ((send, values) in kinds) {
                    service.send(locale)
                    val mail = sent.last()
                    assertEquals(korean, HANGUL.containsMatchIn(mail.subject), mail.subject)
                    assertEquals(korean, HANGUL.containsMatchIn(mail.body), mail.subject)
                    assertContains(mail.body, "<html lang=\"${locale.tag}\"")
                    assertFalse("th:" in mail.body, mail.subject)
                    values.forEach { assertContains(mail.body, it) }
                }
            }
            assertEquals(14, sent.map { it.subject }.toSet().size)
        }

    private companion object {
        const val TO = "kim@example.com"
        val HANGUL = Regex("[가-힣]")
    }
}
