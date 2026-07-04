package com.matoo.core.event.dto

interface UserEventDto : EventDto

data class CommentCreatedEvent(
    val commentId: String,
    val postId: String,
    val userId: String,
    // 아래 3필드는 하위 호환을 위해 nullable + 기본값 null 이다.
    // 구 스키마 이벤트(필드 결측, Redis PEL 잔여분)를 역직렬화하면 Kotlin 기본값 null 이 적용된다.
    // postAuthorId: 알림 수신자(게시글 작성자) userId
    val postAuthorId: String? = null,
    // postTitle: 알림 메일 제목/본문 표시용 게시글 제목
    val postTitle: String? = null,
    // content: 알림 메일 미리보기용 댓글 내용
    val content: String? = null,
) : UserEventDto
