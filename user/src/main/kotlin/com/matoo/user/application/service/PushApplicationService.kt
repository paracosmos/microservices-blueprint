package com.matoo.user.application.service

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.model.PushNotice
import com.matoo.user.application.model.PushSubscribeCommand
import com.matoo.user.application.port.`in`.PushUseCase
import com.matoo.user.application.port.out.PushDelivery
import com.matoo.user.application.port.out.PushSubscriptionCommandPort
import com.matoo.user.application.port.out.PushSubscriptionQueryPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.application.port.out.WebPushSenderPort
import com.matoo.user.domain.model.SupportedLocale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import tools.jackson.databind.ObjectMapper

/**
 * Web push orchestration. Database work runs in transactions; the sends run outside them, side by side.
 *
 * COMPROMISE (shared browsers): an endpoint already held by another member moves to the caller, so whoever learns
 * an endpoint URL can take it over. Endpoints are unguessable capability URLs.
 */
@Service
class PushApplicationService(
    private val commandPort: PushSubscriptionCommandPort,
    private val queryPort: PushSubscriptionQueryPort,
    private val senderPort: WebPushSenderPort,
    private val userQueryPort: UserQueryPort,
    private val objectMapper: ObjectMapper,
    private val txExecutor: TxExecutor,
) : PushUseCase {
    companion object {
        /** Most subscriptions one send reaches: the member's latest ones. */
        const val MAX_TARGETS = 10

        /** Most subscriptions kept per member; older ones are deleted. */
        const val MAX_SUBSCRIPTIONS = 20

        private val log = LoggerFactory.getLogger(PushApplicationService::class.java)
    }

    override suspend fun subscribe(
        userId: String,
        command: PushSubscribeCommand,
    ) {
        txExecutor.tx {
            userQueryPort.findById(userId) ?: throw DomainException(ErrorCode.NOT_FOUND)
            commandPort.upsert(userId, command, MAX_SUBSCRIPTIONS)
        }
    }

    override suspend fun unsubscribe(
        userId: String,
        endpoint: String,
    ) {
        txExecutor.tx {
            commandPort.deactivateByEndpoint(userId, endpoint.trim())
        }
    }

    // One failed send is logged and must not stop the others.
    @Suppress("TooGenericExceptionCaught")
    override suspend fun sendToUser(
        userId: String,
        url: String?,
        notice: (SupportedLocale) -> PushNotice,
    ) {
        val (locale, targets) =
            txExecutor.readTx {
                // A withdrawn or suspended member gets nothing.
                val member = userQueryPort.findById(userId)
                if (member == null || member.suspended) {
                    return@readTx null
                } else {
                    member.locale to queryPort.findActiveByUserId(userId, MAX_TARGETS)
                }
            } ?: return
        if (targets.isEmpty()) return
        val (title, body) = notice(locale)
        val payload =
            objectMapper.writeValueAsString(
                buildMap {
                    put("title", title)
                    put("body", body)
                    if (url != null) put("url", url)
                },
            )
        val outcomes =
            coroutineScope {
                targets
                    .map { sub ->
                        async {
                            try {
                                senderPort.send(sub, payload).also {
                                    if (it == PushDelivery.GONE) deactivate(userId, sub.endpoint)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                log.warn("Web push not delivered. userId={}", userId, e)
                                null
                            }
                        }
                    }.awaitAll()
            }
        log.info(
            "Web push sent. userId={}, delivered={}, skipped={}, gone={}, failed={}",
            userId,
            outcomes.count { it == PushDelivery.DELIVERED },
            outcomes.count { it == PushDelivery.SKIPPED },
            outcomes.count { it == PushDelivery.GONE },
            outcomes.count { it == null },
        )
    }

    // A failed cleanup is logged; the send still counts as gone.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun deactivate(
        userId: String,
        endpoint: String,
    ) {
        try {
            txExecutor.tx { commandPort.deactivateByEndpointGlobal(endpoint) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Gone web push subscription not deactivated. userId={}", userId, e)
        }
    }
}
