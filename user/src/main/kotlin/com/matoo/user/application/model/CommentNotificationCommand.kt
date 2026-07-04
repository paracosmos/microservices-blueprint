package com.matoo.user.application.model

/**
 * CommentCreatedEvent 를 소비자 유스케이스로 전달하기 위한 커맨드.
 * 어댑터(리스너 핸들러)가 이벤트를 이 커맨드로 매핑한다.
 *
 * postAuthorId/postTitle/content 는 구 스키마 이벤트에서 결측될 수 있어 nullable 이다.
 */
data class CommentNotificationCommand(
    val commentId: String,
    val postId: String,
    val commenterId: String,
    val postAuthorId: String?,
    val postTitle: String?,
    val content: String?,
)
