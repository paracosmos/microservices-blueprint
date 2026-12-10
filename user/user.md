com.matoo.user
├─ UserApplication.kt
│
├─ adapter
│   ├─ in
│   │   ├─ auth
│   │   │   └─ AuthMemberAdapter.kt
│   │   ├─ cli
│   │   │   └─ Command.kt              (purge-withdrawn command)
│   │   ├─ grpc
│   │   │   └─ MemberDirectoryGrpcService.kt  (member checks for board)
│   │   ├─ event
│   │   │   ├─ UserEventDispatcher.kt
│   │   │   ├─ UserEventListener.iml
│   │   │   ├─ kafka
│   │   │   └─ redis
│   │   │       ├─ UserRedisRedisEventListener.kt
│   │   │       └─ handler
│   │   │           └─ CommentCreatedHandler.kt
│   │   ├─ ops
│   │   │   └─ OpsController.kt        (internal API, job token)
│   │   ├─ scheduler
│   │   ├─ startup
│   │   │   └─ AdminBootstrapRunner.kt
│   │   └─ web
│   │       ├─ PushController.kt
│   │       ├─ TermsController.kt
│   │       ├─ UserController.kt
│   │       └─ dto
│   │           ├─ EmailRequest.kt
│   │           ├─ GoogleSignupRequest.kt
│   │           ├─ LocalSignupRequest.kt
│   │           ├─ PushSubscribeRequest.kt
│   │           └─ TermsDtos.kt
│   │
│   └─ out
│       ├─ cache
│       │   └─ Key.kt
│       ├─ client
│       │   ├─ GmailSmtpEmailClientAdapter.kt
│       │   ├─ SesEmailClientAdapter.kt
│       │   └─ WebPushClientAdapter.kt
│       ├─ event
│       ├─ persistence
│       │   ├─ KeyRepositoryRedis.kt
│       │   ├─ provider
│       │   │   ├─ ProviderEntity.kt
│       │   │   ├─ ProviderKeyConverter.kt
│       │   │   └─ ProviderMapper.kt
│       │   ├─ push
│       │   │   ├─ PushSubscriptionEntity.kt
│       │   │   ├─ PushSubscriptionJpaRepository.kt
│       │   │   ├─ PushSubscriptionMapper.kt
│       │   │   └─ PushSubscriptionPersistenceAdapter.kt
│       │   ├─ terms
│       │   │   ├─ TermsConsentEntity.kt
│       │   │   ├─ TermsEntity.kt
│       │   │   ├─ TermsJpaRepository.kt
│       │   │   └─ TermsPersistenceAdapter.kt
│       │   └─ user
│       │       ├─ UserEntity.kt
│       │       ├─ UserJpaRepository.kt
│       │       ├─ UserMapper.kt
│       │       └─ UserPersistenceAdapter.kt
│       ├─ session
│       │   └─ AuthSessionAdapter.kt   (ends sessions through the auth module)
│       └─ template
│           └─ ThymeleafTemplateRenderer.kt
│
├─ application
│   ├─ model
│   │   ├─ Consents.kt
│   │   ├─ GoogleSignupCommand.kt
│   │   ├─ LocalSigninCommand.kt
│   │   ├─ LocalSignupCommand.kt
│   │   ├─ OAuthSigninCommand.kt
│   │   ├─ PushSubscribeCommand.kt
│   │   └─ SigninQuery.kt
│   ├─ port
│   │   ├─ in
│   │   │   ├─ EmailUseCase.kt
│   │   │   ├─ PushUseCase.kt
│   │   │   ├─ TermsUseCase.kt
│   │   │   ├─ UserUseCase.kt
│   │   │   └─ WithdrawalUseCase.kt
│   │   └─ out
│   │       ├─ EmailSenderPort.kt
│   │       ├─ PushSubscriptionCommandPort.kt
│   │       ├─ PushSubscriptionQueryPort.kt
│   │       ├─ SessionPort.kt
│   │       ├─ TemplateRendererPort.kt
│   │       ├─ TermsPort.kt
│   │       ├─ UserCommandPort.kt
│   │       ├─ UserQueryPort.kt
│   │       └─ WebPushSenderPort.kt
│   └─ service
│       ├─ EmailApplicationService.kt
│       ├─ PushApplicationService.kt
│       ├─ TermsApplicationService.kt
│       ├─ UserApplicationService.kt
│       └─ WithdrawalApplicationService.kt
│
├─ domain
│   ├─ model
│   │   ├─ notification
│   │   │   ├─ EmailMessage.kt
│   │   │   └─ PushSubscription.kt
│   │   ├─ provider
│   │   │   ├─ Provider.kt
│   │   │   └─ ProviderKey.kt
│   │   ├─ terms
│   │   │   └─ Terms.kt
│   │   └─ user
│   │       └─ User.kt
│   └─ service
│
├─ infrastructure
    ├─ config
    │   ├─ OpenApiConfig.kt
    │   ├─ UserModuleConfig.kt
    │   ├─ email
    │   │   ├─ AwsSesConfig.kt
    │   │   ├─ AwsSesProperties.kt
    │   │   ├─ EmailConfig.kt
    │   │   └─ EmailProperties.kt
    │   ├─ event
    │   │   └─ UserTopicHandlersConfig.kt
    │   ├─ jpa
    │   │   └─ JpaAuditingConfig.kt
    │   ├─ redis
    │   │   ├─ AbstractRedisEventListener.kt
    │   │   └─ RedisConfig.kt
    │   ├─ webpush
    │   │   ├─ WebPushConfig.kt
    │   │   └─ WebPushProperties.kt
    │   └─ withdrawal
    │       └─ WithdrawalProperties.kt
    └─ logging
