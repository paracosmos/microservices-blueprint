package com.matoo.user.domain.model.user

import com.matoo.core.constant.IdType
import com.matoo.core.dto.OAuthProvider
import com.matoo.user.domain.model.provider.Provider
import com.matoo.user.domain.model.provider.ProviderKey
import java.time.Instant

class User private constructor(
    val userId: IdType,
    val email: String,
    private var password: String?,
    private var name: String?,
    private val providers: MutableSet<Provider> = mutableSetOf(),
    val createdAt: Instant = Instant.now(),
    /** null for ordinary members, "admin" for admins. Granted with SQL only, never through the API. */
    val role: String? = null,
) {
    private var updatedAt: Instant? = null

    init {
        require(email.isNotBlank()) { "email must not be blank" }
    }

    // Sign-up
    // If a LOCAL provider exists (= a local password is already set), never overwrite it (prevents account takeover).
    // The upper layer (application service) filters duplicate emails first as CONFLICT,
    // but the domain also keeps the invariant, closing the path where an anonymous re-registration resets the password.
    fun registerLocal(encodedPassword: String) {
        require(!hasProvider(ProviderKey.LOCAL)) { "local provider already registered" }
        providers.add(Provider.local(this))
        password = encodedPassword
        touch()
    }

    fun registerOAuth(
        oauthProvider: OAuthProvider,
        providerUid: String,
        providerName: String? = null,
        providerPicture: String? = null,
    ): Boolean {
        var touched = false

        val providerKey = ProviderKey.fromOAuthProvider(oauthProvider)
        val provider = providers.firstOrNull { it.providerKey == providerKey }

        if (provider == null) {
            providers.add(
                Provider.oauth(oauthProvider, providerUid, providerName, providerPicture),
            )
            touched = touch()
        } else {
            if (provider.hasNameTouched(providerName) || provider.hasPictureTouched(providerPicture)) {
                touched = touch()
            }
        }

        if (name == null && !providerName.isNullOrBlank()) {
            name = providerName
            touched = touch()
        }
        return touched
    }

    // Sign-in
    fun verifyPassword(
        raw: String,
        matcher: (String, String) -> Boolean,
    ) {
        requireNotNull(password) { "local account does not exist" }
        require(matcher(raw, password!!)) { "invalid password" }
    }

    /** Swaps the stored hash for a stronger one of the same password. */
    fun replacePasswordHash(encodedPassword: String) {
        requireNotNull(password) { "local account does not exist" }
        password = encodedPassword
        touch()
    }

    private fun touch(): Boolean {
        updatedAt = Instant.now()
        return true
    }

    fun encodedPassword(): String? = password

    fun providers(): Set<Provider> = providers.toSet()

    fun name(): String? = name

    fun hasProvider(key: ProviderKey): Boolean = providers.any { it.providerKey == key }

    override fun toString(): String = "User(userId=$userId, email=$email)"

    companion object {
        fun create(
            userId: IdType,
            email: String,
            name: String?,
        ): User =
            User(
                userId = userId,
                email = email,
                name = name,
                password = null,
                providers = mutableSetOf(),
                createdAt = Instant.now(),
            )

        fun retrieve(
            userId: IdType,
            email: String,
            password: String?,
            name: String?,
            createdAt: Instant,
            providers: Set<Provider>,
            role: String? = null,
        ): User =
            User(
                userId = userId,
                email = email,
                name = name,
                password = password,
                providers = providers.toMutableSet(),
                createdAt = createdAt,
                role = role,
            )
    }
}
