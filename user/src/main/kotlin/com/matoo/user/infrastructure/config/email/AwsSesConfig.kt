package com.matoo.user.infrastructure.config.email

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import software.amazon.awssdk.auth.credentials.AnonymousCredentialsProvider
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.sesv2.SesV2Client

@Configuration
@EnableConfigurationProperties(SesProperties::class)
class AwsSesConfig(
    private val props: SesProperties,
) {
    @Bean
    fun sesV2Client(): SesV2Client {
        // Blank keys (mail off, APP__MAIL__ENABLED=false) still build the client, which is
        // never called then.
        val credentials =
            if (props.accessKey.isBlank() || props.secretKey.isBlank()) {
                AnonymousCredentialsProvider.create()
            } else {
                StaticCredentialsProvider.create(AwsBasicCredentials.create(props.accessKey, props.secretKey))
            }
        return SesV2Client
            .builder()
            .credentialsProvider(credentials)
            .region(Region.of(props.region)) // .region(Region.AP_NORTHEAST_2)
            .build()
    }
}
