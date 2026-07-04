package com.matoo.user.application.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.model.PushSubscribeCommand
import com.matoo.user.application.port.`in`.PushUseCase
import com.matoo.user.application.port.out.PushSubscriptionCommandPort
import com.matoo.user.application.port.out.PushSubscriptionQueryPort
import com.matoo.user.application.port.out.WebPushSenderPort
import org.springframework.stereotype.Service

@Service
class PushApplicationService(
    private val commandPort: PushSubscriptionCommandPort,
    private val queryPort: PushSubscriptionQueryPort,
    private val senderPort: WebPushSenderPort,
    private val objectMapper: ObjectMapper,
    private val txExecutor: TxExecutor,
) : PushUseCase {
    override suspend fun subscribe(
        userId: String,
        command: PushSubscribeCommand,
    ) {
        txExecutor.tx {
            commandPort.upsert(userId, command)
        }
    }

    override suspend fun unsubscribe(
        userId: String,
        endpoint: String,
    ) {
        txExecutor.tx {
            commandPort.deactivateByEndpoint(userId, endpoint)
        }
    }

    override suspend fun sendToUser(
        userId: String,
        title: String,
        body: String,
    ) {
        val subs =
            txExecutor.readTx {
                queryPort.findActiveByUserId(userId)
            }
        if (subs.isEmpty()) return
        val payload =
            objectMapper.writeValueAsString(
                mapOf(
                    "title" to title,
                    "body" to body,
                ),
            )
        // todo 각 subscription에 전송 (병렬 필요하면 async로 확장 가능)
        subs.forEach { sub ->
            // 외부 웹푸시 전송(suspend)은 tx 밖에서 수행한다.
            val ok = senderPort.send(sub, payload)
            // invalid면 비활성화 정리
            if (!ok) {
                txExecutor.tx {
                    commandPort.deactivateByEndpointGlobal(sub.endpoint)
                }
            }
        }
    }
}
