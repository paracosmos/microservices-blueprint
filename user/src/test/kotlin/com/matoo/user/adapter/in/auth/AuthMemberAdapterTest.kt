package com.matoo.user.adapter.`in`.auth

import com.matoo.auth.application.model.OAuthSigninRequest
import com.matoo.auth.domain.model.OAuthProvider
import com.matoo.core.constant.EmailType
import com.matoo.core.constant.IdType
import com.matoo.user.application.model.OAuthSignin
import com.matoo.user.application.model.OAuthSigninCommand
import com.matoo.user.application.port.`in`.TotpUseCase
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.user.LinkOutcome
import com.matoo.user.domain.model.user.UnlinkOutcome
import kotlinx.coroutines.runBlocking
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

class AuthMemberAdapterTest {
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("unused: ${method.name}") } as T

    private val commands = mutableListOf<OAuthSigninCommand>()
    private val unlinked = mutableListOf<ProviderKey>()
    private val users =
        object : UserUseCase by unused<UserUseCase>() {
            override suspend fun signinOAuth(command: OAuthSigninCommand): OAuthSignin {
                commands += command
                return OAuthSignin.LinkRequired("m-1")
            }

            override suspend fun linkOAuth(
                userId: IdType,
                command: OAuthSigninCommand,
            ): LinkOutcome {
                commands += command
                return LinkOutcome.LINKED
            }

            override suspend fun unlinkOAuth(
                userId: IdType,
                provider: ProviderKey,
            ): UnlinkOutcome {
                unlinked += provider
                return UnlinkOutcome.REMOVED
            }
        }
    private val adapter = AuthMemberAdapter(users, unused<TotpUseCase>())

    @Test
    fun `an identity keeps its provider and its data`() =
        runBlocking {
            for ((provider, key) in listOf(OAuthProvider.GOOGLE to ProviderKey.GOOGLE, OAuthProvider.GITHUB to ProviderKey.GITHUB)) {
                val request = OAuthSigninRequest(EmailType("kim@example.com"), provider, "uid", "kim", "https://example.com/p.png")
                commands.clear()
                unlinked.clear()

                adapter.signinOAuth(request)
                adapter.linkOAuth("m-1", request)
                adapter.unlinkOAuth("m-1", provider)

                val command = OAuthSigninCommand("kim@example.com", key, "uid", "kim", "https://example.com/p.png")
                assertEquals(listOf(command, command), commands)
                assertEquals(listOf(key), unlinked)
            }
        }
}
