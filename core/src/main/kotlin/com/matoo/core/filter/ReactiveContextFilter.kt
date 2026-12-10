package com.matoo.core.filter

import com.matoo.core.constant.TraceConstants
import org.slf4j.MDC
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilter
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono

@Component
class ReactiveContextFilter : WebFilter {
    override fun filter(
        exchange: ServerWebExchange,
        chain: WebFilterChain,
    ): Mono<Void> {
        // Only the log context gets the placeholder; the request header stays absent so handlers can tell an anonymous caller.
        val userId = exchange.request.headers.getFirst(TraceConstants.HEADER_USER_ID) ?: TraceConstants.HEADER_UNKNOWN

        MDC.put(TraceConstants.CTX_USER_ID, userId)

        return chain
            .filter(exchange)
            .contextWrite { ctx ->
                ctx.put(TraceConstants.CTX_USER_ID, userId)
            }.doFinally { MDC.clear() }
    }
}
