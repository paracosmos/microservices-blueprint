package com.matoo.board.infrastructure.config

import blueprint.user.v1.MemberDirectoryGrpcKt.MemberDirectoryCoroutineStub
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.grpc.client.GrpcChannelFactory
import java.net.URI

/** The gRPC channel to user. The channel connects on first use, so board starts while user is down. */
@Configuration
class MemberClientConfig {
    @Bean
    fun memberDirectoryStub(
        channels: GrpcChannelFactory,
        @Value("\${members.user-grpc-url}") url: String,
    ): MemberDirectoryCoroutineStub = MemberDirectoryCoroutineStub(channels.createChannel(target(url)))

    companion object {
        /** `http://host:port` (the setting shared with the Rust service) as a gRPC target, `host:port`. */
        fun target(url: String): String {
            val uri = URI(url)
            require(uri.scheme == "http" && uri.host != null && uri.port > 0) {
                "members.user-grpc-url must be http://host:port, got $url"
            }
            return "${uri.host}:${uri.port}"
        }
    }
}
