package com.matoo.board.infrastructure.storage

import com.matoo.core.storage.StorageProperties
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilter
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono

/**
 * Answers 503 on the file endpoints while file storage is off (APP__STORAGE__ENABLED=false).
 * A runtime check, not a bean condition: a native image fixes bean conditions at build time.
 */
@Component
class StorageOffFilter(
    private val props: StorageProperties,
) : WebFilter {
    override fun filter(
        exchange: ServerWebExchange,
        chain: WebFilterChain,
    ): Mono<Void> {
        if (props.enabled ||
            !exchange.request.path
                .value()
                .startsWith(FILES_PATH)
        ) {
            return chain.filter(exchange)
        }
        exchange.response.statusCode = HttpStatus.SERVICE_UNAVAILABLE
        return exchange.response.setComplete()
    }

    private companion object {
        const val FILES_PATH = "/api/v1/files"
    }
}
