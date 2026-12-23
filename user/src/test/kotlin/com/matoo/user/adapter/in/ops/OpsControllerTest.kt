package com.matoo.user.adapter.`in`.ops

import com.matoo.auth.adapter.out.crypto.AesGcmSecretSealer
import com.matoo.auth.infrastructure.config.AuthProperties
import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.user.adapter.`in`.auth.InMemoryTotp
import com.matoo.user.adapter.`in`.auth.TotpKeyRotation
import com.matoo.user.application.model.LocalSigninCommand
import com.matoo.user.application.model.LocalSignupCommand
import com.matoo.user.application.model.MemberView
import com.matoo.user.application.model.OAuthSigninCommand
import com.matoo.user.application.model.PasswordChange
import com.matoo.user.application.model.Restorable
import com.matoo.user.application.model.SigninQuery
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.application.port.`in`.WithdrawalUseCase
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.test.web.reactive.server.WebTestClient
import java.util.Base64

class OpsControllerTest {
    private class Purge : WithdrawalUseCase {
        var calls = 0

        override suspend fun withdraw(userId: IdType) = Unit

        override suspend fun restore(userId: IdType) = false

        override suspend fun findRestorable(email: String): Restorable? = null

        override suspend fun purgeWithdrawn(): Int = 3.also { calls++ }
    }

    private class Republish : UserUseCase {
        var calls = 0

        override suspend fun republishMembers(): Int = 2.also { calls++ }

        override suspend fun signupLocal(command: LocalSignupCommand): MemberView = error("unused")

        override suspend fun signinLocal(command: LocalSigninCommand): SigninQuery? = error("unused")

        override suspend fun signinOAuth(command: OAuthSigninCommand): com.matoo.user.application.model.OAuthSignin = error("unused")

        override suspend fun linkOAuth(
            userId: IdType,
            command: OAuthSigninCommand,
        ): com.matoo.user.domain.model.user.LinkOutcome = error("unused")

        override suspend fun signInMethods(userId: IdType): com.matoo.user.application.model.SignInMethodsView? = error("unused")

        override suspend fun unlinkOAuth(
            userId: IdType,
            provider: com.matoo.user.domain.model.provider.ProviderKey,
        ): com.matoo.user.domain.model.user.UnlinkOutcome = error("unused")

        override suspend fun findActive(userId: IdType): SigninQuery? = error("unused")

        override suspend fun me(userId: IdType): MemberView = error("unused")

        override suspend fun changeProfile(
            userId: IdType,
            nickname: String?,
            locale: String?,
        ): MemberView = error("unused")

        override suspend fun checkPassword(
            userId: IdType,
            current: String,
        ): PasswordChange? = error("unused")

        override suspend fun changePassword(
            userId: IdType,
            current: String,
            new: String,
        ): PasswordChange = error("unused")
    }

    private val rotation =
        AuthProperties(mfa = AuthProperties.Mfa(enabled = true, encryptionKey = Base64.getEncoder().encodeToString(ByteArray(32)))).let {
            TotpKeyRotation(it, AesGcmSecretSealer(it), InMemoryTotp())
        }

    private fun client(
        token: String,
        purge: Purge = Purge(),
        republish: Republish = Republish(),
    ) = WebTestClient
        .bindToController(OpsController(purge, republish, rotation, token))
        .controllerAdvice(GlobalExceptionHandler())
        .build()

    private fun WebTestClient.purge(authorization: String?) =
        post()
            .uri("/internal/v1/users/purge-withdrawn")
            .apply { if (authorization != null) header(HttpHeaders.AUTHORIZATION, authorization) }
            .exchange()

    @Test
    fun `the purge needs the job token and answers the count`() {
        val purge = Purge()
        val client = client("s3cret", purge)
        client
            .purge("Bearer s3cret")
            .expectStatus()
            .isOk
            .expectBody()
            .json("""{"purged":3}""")
        client.purge("Bearer s3cre").expectStatus().isUnauthorized
        client.purge("s3cret").expectStatus().isUnauthorized
        client
            .purge(null)
            .expectStatus()
            .isUnauthorized
            .expectHeader()
            .contentType("application/problem+json")
        assert(purge.calls == 1)
    }

    @Test
    fun `republishing needs the job token and answers the batches`() {
        val republish = Republish()
        val client = client("s3cret", republish = republish)
        val call = { authorization: String ->
            client
                .post()
                .uri("/internal/v1/users/republish-members")
                .header(HttpHeaders.AUTHORIZATION, authorization)
                .exchange()
        }
        call("Bearer s3cret")
            .expectStatus()
            .isOk
            .expectBody()
            .json("""{"batches":2}""")
        call("Bearer nope").expectStatus().isUnauthorized
        assert(republish.calls == 1)
    }

    @Test
    fun `re-encryption needs the job token and answers the counts`() {
        val call = { authorization: String ->
            client("s3cret")
                .post()
                .uri("/internal/v1/users/reencrypt-totp")
                .header(HttpHeaders.AUTHORIZATION, authorization)
                .exchange()
        }
        call("Bearer s3cret")
            .expectStatus()
            .isOk
            .expectBody()
            .json("""{"resealed":0,"failed":0,"keyVersion":1}""")
        call("Bearer nope").expectStatus().isUnauthorized
    }

    @Test
    fun `without a job token the API is off`() {
        client("").purge("Bearer ").expectStatus().isNotFound
    }
}
