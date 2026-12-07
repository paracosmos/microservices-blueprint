package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.requireStatus
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.util.CoreUtil
import com.matoo.user.application.model.LocalSigninCommand
import com.matoo.user.application.model.LocalSignupCommand
import com.matoo.user.application.model.OAuthSigninCommand
import com.matoo.user.application.model.SigninQuery
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.user.User
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service

@Service
class UserApplicationService(
    private val userCommandPort: UserCommandPort,
    private val userQueryPort: UserQueryPort,
    private val passwordEncoder: PasswordEncoder,
    private val txExecutor: TxExecutor,
//    @PersistenceContext private val em: EntityManager
) : UserUseCase {
    override suspend fun signupLocal(command: LocalSignupCommand): Boolean {
        // 이미 활성 계정이 존재하는 이메일로의 signup/local 은 거부한다(익명 공개 엔드포인트).
        //  - LOCAL 보유 계정: 비밀번호를 덮어써 계정을 탈취하는 것을 막는다.
        //  - OAuth-only 계정: 익명 요청으로 LOCAL 비밀번호를 연결(탈취)하는 것을 막는다.
        //    (기존 계정에 로컬 비밀번호를 추가하는 계정 연동은 인증된 별도 흐름이어야 한다.)
        // soft-delete 된 계정은 findByEmail(@SQLRestriction) 에서 제외되므로 여기서 걸리지 않고,
        // 새 계정 저장 시 email unique 충돌 → DB unique 제약이 최종 방어선이다.
        val user =
            User.create(
                userId = CoreUtil.generateId(),
                email = command.email,
                name = command.name,
            )
        user.registerLocal(
            encodedPassword = checkNotNull(passwordEncoder.encode(command.password)),
        )
        try {
            // check-then-act(findByEmail + save)를 단일 tx 로 원자화해 두-커넥션 창을 없앤다.
            txExecutor.tx {
                val existing = userQueryPort.findByEmail(command.email)
                requireStatus(existing == null, ErrorCode.CONFLICT) { "EMAIL_ALREADY_REGISTERED" }
                userCommandPort.save(user)
            }
        } catch (e: DataIntegrityViolationException) {
            // flush-at-commit 로 인해 unique 위반은 tx 블록 밖에서 표면화된다.
            // 변환/재조회는 롤백된 세션과 무관한 별도 readTx 에서 수행한다.
            val exists = readExistsByEmail(user.email)
            requireStatus(!exists, ErrorCode.CONFLICT) { "ACCOUNT_RECOVERY_REQUIRED" }
            throw e
        }
        return true
    }

    override suspend fun signinLocal(command: LocalSigninCommand): SigninQuery {
        val user =
            txExecutor.readTx { userQueryPort.findByEmail(command.email) }
                ?: throw DomainException(ErrorCode.NOT_FOUND)
        // 비밀번호 매칭은 순수 함수이므로 tx 밖에서 검증한다.
        try {
            user.verifyPassword(
                raw = command.password,
                matcher = { raw, encoded -> passwordEncoder.matches(raw, encoded) },
            )
        } catch (_: IllegalArgumentException) {
            throw DomainException(ErrorCode.UNAUTHORIZED)
        }
        return SigninQuery(
            userId = user.userId,
            email = user.email,
        )
    }

    override suspend fun signinOAuth(command: OAuthSigninCommand): SigninQuery =
        txExecutor.tx {
            // find + 조건부 save 를 단일 tx 로 원자화한다.
            val user =
                userQueryPort.findByEmail(command.email)
                    ?: User.create(
                        userId = CoreUtil.generateId(),
                        email = command.email,
                        name = null,
                    )
            val touched =
                user.registerOAuth(
                    oauthProvider = command.oauthProvider,
                    providerUid = command.providerUid,
                    providerName = command.providerName,
                    providerPicture = command.providerPicture,
                )
            if (touched) {
                userCommandPort.save(user)
            }
            SigninQuery(
                userId = user.userId,
                email = user.email,
            )
        }

    override suspend fun signoff(userId: IdType) {
        txExecutor.tx { userCommandPort.deleteById(userId) }
    }

    // 복구는 호출자 본인(X-User-Id) 계정에 대해서만 허용한다.
    // 임의 이메일을 body 로 받아 무인가로 되살리던 기존 방식은 계정 탈취 경로였다.
    override suspend fun restore(userId: IdType) {
        txExecutor.tx {
            userQueryPort.restoreByUserId(userId)
        }
    }

    private suspend fun readExistsByEmail(email: String): Boolean = txExecutor.readTx { userQueryPort.existsByEmail(email) }
}
