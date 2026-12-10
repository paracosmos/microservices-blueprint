package com.matoo.user.application.service

import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.util.CoreUtil
import com.matoo.user.application.port.`in`.AdminBootstrapUseCase
import com.matoo.user.application.port.`in`.AdminCreation
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.user.AdminAccount
import com.matoo.user.domain.model.user.User
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service

@Service
class AdminBootstrapApplicationService(
    private val userCommandPort: UserCommandPort,
    private val userQueryPort: UserQueryPort,
    private val passwordEncoder: PasswordEncoder,
    private val txExecutor: TxExecutor,
    private val hashing: CoroutineDispatcher = Dispatchers.Default,
) : AdminBootstrapUseCase {
    override suspend fun bootstrapAdmin(
        email: String,
        password: String,
    ): AdminCreation =
        create(email, password) {
            when {
                userQueryPort.existsActiveAdmin() -> AdminCreation.ADMIN_EXISTS
                userQueryPort.existsByEmail(it) -> AdminCreation.EMAIL_TAKEN
                else -> null
            }
        }

    override suspend fun seedAdmin(
        email: String,
        password: String,
    ): AdminCreation = create(email, password) { if (userQueryPort.hasAnyUser()) AdminCreation.NOT_EMPTY else null }

    /** Saves the admin in one transaction unless [refuse] gives a reason not to. */
    private suspend fun create(
        email: String,
        password: String,
        refuse: (String) -> AdminCreation?,
    ): AdminCreation {
        val normalized = AdminAccount.normalizeEmail(email)
        require(AdminAccount.isEmail(normalized)) { "not an email address" }
        require(AdminAccount.isPassword(password)) {
            "the password needs ${AdminAccount.MIN_PASSWORD} to ${AdminAccount.MAX_PASSWORD} characters"
        }
        val user = User.create(userId = CoreUtil.generateId(), email = normalized, name = AdminAccount.NAME)
        user.registerLocal(encodedPassword = checkNotNull(withContext(hashing) { passwordEncoder.encode(password) }))
        return try {
            txExecutor.tx {
                refuse(normalized) ?: run {
                    userCommandPort.save(user)
                    check(userCommandPort.grantAdmin(user.userId) == 1) { "the new admin row was not updated" }
                    AdminCreation.CREATED
                }
            }
        } catch (e: DataIntegrityViolationException) {
            // A concurrent start may have taken the email first; anything else is a real failure.
            if (txExecutor.readTx { userQueryPort.existsByEmail(normalized) }) AdminCreation.EMAIL_TAKEN else throw e
        }
    }
}
