package com.matoo.user.application.port.`in`

import com.matoo.user.application.model.CommentNotificationCommand

fun interface CommentNotificationUseCase {
    /**
     * 댓글 생성 이벤트를 받아 게시글 작성자에게 알림(이메일 + 웹푸시)을 발송한다.
     *
     * @return 이벤트 리스너의 ack 여부. Redis Streams 리스너에는 재클레임(XCLAIM/XAUTOCLAIM) 기구가
     *   없어 false 는 재시도가 아니라 PEL 무한 누적(누수)이 된다. 따라서 처리 불가/발송 실패도
     *   로그 후 true 를 반환해 PEL 을 정리한다(무한 보존 금지).
     */
    suspend fun notify(command: CommentNotificationCommand): Boolean
}
