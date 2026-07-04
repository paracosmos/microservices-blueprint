package com.matoo.user.infrastructure.config.notification

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 알림 메일에 들어갈 게시글 링크 base URL.
 *
 * 기본값은 placeholder 이며, 배포 환경에서 application.yml `notification.post-url-base`
 * (env NOTIFICATION_POST_URL_BASE)로 오버라이드한다. 값이 없어도 바인딩·컨텍스트 로드가
 * 실패하지 않도록 기본값을 둔다.
 */
@ConfigurationProperties(prefix = "notification")
data class NotificationProperties(
    val postUrlBase: String = "https://matoo.app",
)
