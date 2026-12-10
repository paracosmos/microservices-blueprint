package com.matoo.user.application.service

import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.util.CoreUtil
import com.matoo.user.application.port.`in`.AdminBootstrapUseCase
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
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
    override suspend fun createAdmin(
        email: String,
        password: String,
    ): Boolean {
        val normalized = email.trim().lowercase()
        val user = User.create(userId = CoreUtil.generateId(), email = normalized, name = ADMIN_NAME)
        user.registerLocal(encodedPassword = checkNotNull(withContext(hashing) { passwordEncoder.encode(password) }))
        return try {
            txExecutor.tx {
                if (userQueryPort.findByEmail(normalized) != null) return@tx false
                userCommandPort.save(user)
                userCommandPort.grantAdmin(user.userId)
                true
            }
        } catch (_: DataIntegrityViolationException) {
            // Another instance created the same email first.
            false
        }
    }

    override suspend fun hasAdmin(): Boolean = txExecutor.readTx { userQueryPort.existsActiveAdmin() }

    private companion object {
        const val ADMIN_NAME = "admin"
    }
}
