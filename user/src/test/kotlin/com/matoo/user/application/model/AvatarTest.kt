package com.matoo.user.application.model

import com.matoo.user.domain.model.provider.Provider
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.user.User
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AvatarTest {
    private val at = Instant.parse("2026-12-24T03:00:00Z")
    private val google = "https://lh3.googleusercontent.com/a/kim=s96-c"
    private val github = "https://avatars.githubusercontent.com/u/9?v=4"

    private fun linked(
        key: ProviderKey,
        picture: String?,
        linkedAt: Instant = at,
    ) = Provider("p-$key", key, "uid-$key", providerPicture = picture, createdAt = linkedAt)

    private fun member(vararg providers: Provider) = User.retrieve("m-1", "kim@example.com", null, "kim", at, providers.toSet())

    @Test
    fun `an upload wins, then the provider linked last that has a photo`() {
        val both = member(linked(ProviderKey.GOOGLE, google), linked(ProviderKey.GITHUB, github, at.plusSeconds(1)))
        assertEquals(AvatarView("https://files.example/a", "upload"), both.avatar("https://files.example/a"))
        assertEquals(AvatarView(github, "github"), both.avatar(null))
        val withoutPicture = member(linked(ProviderKey.GOOGLE, google), linked(ProviderKey.GITHUB, null, at.plusSeconds(1)))
        assertEquals(AvatarView(google, "google"), withoutPicture.avatar(null))
        assertNull(member(linked(ProviderKey.LOCAL, null)).avatar(null))
    }

    @Test
    fun `a link outside the provider's image hosts is not shown`() {
        listOf(
            "http://lh3.googleusercontent.com/a",
            "https://lh3.googleusercontent.com.evil.example/a",
            "https://kim@lh3.googleusercontent.com/a",
            "https://lh3.googleusercontent.com:8443/a",
            "https://lh7.googleusercontent.com/a",
            github,
            "not a url",
            google + "a".repeat(2048),
        ).forEach { assertNull(member(linked(ProviderKey.GOOGLE, it)).avatar(null), it) }
    }

    @Test
    fun `a sign-in follows the provider's photo, also when it is gone`() {
        val provider = linked(ProviderKey.GOOGLE, google)
        assertEquals(false, provider.hasPictureTouched(google))
        assertEquals(true, provider.hasPictureTouched(" "))
        assertNull(provider.providerPicture)
    }
}
