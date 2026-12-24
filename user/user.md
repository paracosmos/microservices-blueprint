com.matoo.user
├─ UserApplication.kt
│
├─ adapter
│   ├─ in
│   │   ├─ auth
│   │   │   ├─ AuthLocalSignInAdapter.kt
│   │   │   └─ AuthMemberAdapter.kt
│   │   ├─ cli
│   │   │   └─ Command.kt  (purge-withdrawn command)
│   │   ├─ event
│   │   │   ├─ UserEventDispatcher.kt
│   │   │   ├─ amqp
│   │   │   │   └─ UserAmqpEventListener.kt
│   │   │   └─ redis
│   │   │       ├─ UserRedisRedisEventListener.kt
│   │   │       └─ handler
│   │   │           └─ CommentCreatedHandler.kt
│   │   ├─ ops
│   │   │   └─ OpsController.kt  (internal API, job token)
│   │   ├─ startup
│   │   │   ├─ AdminBootstrapRunner.kt
│   │   │   └─ AdminPlan.kt
│   │   └─ web
│   │       ├─ AccountRecoveryController.kt
│   │       ├─ AdminMemberAuditController.kt
│   │       ├─ AdminMemberController.kt
│   │       ├─ AdminTermsController.kt
│   │       ├─ EmailVerificationController.kt
│   │       ├─ NotificationController.kt
│   │       ├─ PasswordResetController.kt
│   │       ├─ PushController.kt
│   │       ├─ SuspendedMemberFilter.kt  (403 for the tokens still valid)
│   │       ├─ TermsController.kt
│   │       ├─ UserController.kt
│   │       └─ dto
│   │           ├─ AdminMemberDtos.kt
│   │           ├─ AdminTermsDtos.kt
│   │           ├─ EmailRequest.kt
│   │           ├─ EmailVerificationConfirmRequest.kt
│   │           ├─ GoogleSignupRequest.kt
│   │           ├─ LocalSignupRequest.kt
│   │           ├─ NotificationDtos.kt
│   │           ├─ PasswordResetRequest.kt
│   │           ├─ PushSubscribeRequest.kt
│   │           ├─ RecoveryConfirmRequest.kt
│   │           ├─ RecoveryRequestRequest.kt
│   │           └─ TermsDtos.kt
│   └─ out
│       ├─ cache
│       │   ├─ Key.kt
│       │   ├─ NotificationDedupRedisAdapter.kt
│       │   ├─ RecoveryCodeRedisAdapter.kt
│       │   └─ VerificationTokenRedisAdapter.kt
│       ├─ client
│       │   ├─ GmailSmtpEmailClientAdapter.kt
│       │   ├─ ResendEmailClientAdapter.kt
│       │   ├─ SesEmailClientAdapter.kt
│       │   └─ WebPushClientAdapter.kt
│       ├─ persistence
│       │   ├─ KeyRepositoryRedis.kt
│       │   ├─ notification
│       │   │   ├─ NotificationEntity.kt
│       │   │   ├─ NotificationJpaRepository.kt
│       │   │   └─ NotificationPersistenceAdapter.kt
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
│       │       ├─ AdminMemberPersistenceAdapter.kt
│       │       ├─ LocalPasswordPersistenceAdapter.kt
│       │       ├─ UserEntity.kt
│       │       ├─ UserJpaRepository.kt
│       │       ├─ UserMapper.kt
│       │       └─ UserPersistenceAdapter.kt
│       ├─ session
│       │   └─ AuthSessionAdapter.kt  (ends sessions, keeps the revocation list)
│       └─ template
│           └─ ThymeleafTemplateRenderer.kt
│
├─ application
│   ├─ model
│   │   ├─ AdminMember.kt
│   │   ├─ CommentNotificationCommand.kt
│   │   ├─ Consents.kt
│   │   ├─ GoogleSignupCommand.kt
│   │   ├─ LocalSigninCommand.kt
│   │   ├─ LocalSignupCommand.kt
│   │   ├─ MemberView.kt
│   │   ├─ OAuthSigninCommand.kt
│   │   ├─ PasswordChange.kt
│   │   ├─ PasswordReset.kt
│   │   ├─ PushSubscribeCommand.kt
│   │   ├─ SigninQuery.kt
│   │   └─ TermsDraft.kt
│   ├─ port
│   │   ├─ in
│   │   │   ├─ AccountRecoveryUseCase.kt
│   │   │   ├─ AdminBootstrapUseCase.kt
│   │   │   ├─ AdminMemberUseCase.kt
│   │   │   ├─ AdminTermsUseCase.kt
│   │   │   ├─ CommentNotificationUseCase.kt
│   │   │   ├─ EmailUseCase.kt
│   │   │   ├─ EmailVerificationUseCase.kt
│   │   │   ├─ LocalLinkUseCase.kt
│   │   │   ├─ NotificationInboxUseCase.kt
│   │   │   ├─ PasswordResetUseCase.kt
│   │   │   ├─ PushUseCase.kt
│   │   │   ├─ TermsUseCase.kt
│   │   │   ├─ UserUseCase.kt
│   │   │   └─ WithdrawalUseCase.kt
│   │   └─ out
│   │       ├─ AdminMemberPort.kt
│   │       ├─ EmailSenderPort.kt
│   │       ├─ LocalPasswordPort.kt
│   │       ├─ NotificationDedupPort.kt
│   │       ├─ NotificationPort.kt
│   │       ├─ PushSubscriptionCommandPort.kt
│   │       ├─ PushSubscriptionQueryPort.kt
│   │       ├─ RecoveryCodeStorePort.kt
│   │       ├─ SessionPort.kt
│   │       ├─ TemplateRendererPort.kt
│   │       ├─ TermsPort.kt
│   │       ├─ UserCommandPort.kt
│   │       ├─ UserQueryPort.kt
│   │       ├─ VerificationTokenPort.kt
│   │       └─ WebPushSenderPort.kt
│   └─ service
│       ├─ AccountRecoveryApplicationService.kt
│       ├─ AdminBootstrapApplicationService.kt
│       ├─ AdminMemberApplicationService.kt
│       ├─ AdminTermsApplicationService.kt
│       ├─ CodeMailTasks.kt
│       ├─ CommentNotificationApplicationService.kt
│       ├─ EmailApplicationService.kt
│       ├─ EmailVerificationApplicationService.kt
│       ├─ LocalLinkApplicationService.kt
│       ├─ MemberChangeLock.kt  (one change to a member at a time)
│       ├─ NotificationInboxApplicationService.kt
│       ├─ PasswordResetApplicationService.kt
│       ├─ PushApplicationService.kt
│       ├─ TermsApplicationService.kt
│       ├─ UserApplicationService.kt
│       └─ WithdrawalApplicationService.kt
│
├─ domain
│   └─ model
│       ├─ notification
│       │   ├─ EmailMessage.kt
│       │   ├─ Notification.kt
│       │   └─ PushSubscription.kt
│       ├─ provider
│       │   ├─ Provider.kt
│       │   └─ ProviderKey.kt
│       ├─ recovery
│       │   └─ RecoveryCode.kt
│       ├─ terms
│       │   └─ Terms.kt
│       └─ user
│           ├─ AdminAccount.kt
│           └─ User.kt
│
└─ infrastructure
    └─ config
        ├─ BackgroundTasks.kt
        ├─ OpenApiConfig.kt
        ├─ PasswordHashing.kt
        ├─ UserModuleConfig.kt
        ├─ admin
        │   └─ AdminConfig.kt
        ├─ amqp
        │   └─ UserAmqpConfig.kt
        ├─ email
        │   ├─ AwsSesConfig.kt
        │   ├─ EmailConfig.kt
        │   ├─ EmailProperties.kt
        │   ├─ EmailVerificationConfig.kt
        │   └─ SesProperties.kt
        ├─ event
        │   ├─ UserEventsProperties.kt
        │   └─ UserTopicHandlersConfig.kt
        ├─ jpa
        │   └─ JpaAuditingConfig.kt
        ├─ notification
        │   ├─ NotificationConfig.kt
        │   └─ NotificationProperties.kt
        ├─ recovery
        │   ├─ RecoveryConfig.kt
        │   └─ RecoveryProperties.kt
        ├─ webpush
        │   ├─ BouncyCastleRuntimeHints.kt
        │   ├─ WebPushConfig.kt
        │   └─ WebPushProperties.kt
        └─ withdrawal
            └─ WithdrawalProperties.kt
