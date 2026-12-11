com.matoo.board
├─ BoardApplication.kt
│
├─ adapter
│   ├─ in
│   │   ├─ scheduler
│   │   │   ├─ OutboxRelayRunner.kt
│   │   │   └─ PendingFileSweepRunner.kt
│   │   └─ web
│   │       ├─ AdminPostController.kt
│   │       ├─ BoardFileController.kt
│   │       ├─ PostController.kt
│   │       └─ dto
│   │           ├─ BoardResponses.kt
│   │           ├─ CommentCreateRequest.kt
│   │           └─ PostCreateRequest.kt
│   └─ out
│       ├─ client
│       │   ├─ S3StorageClient.kt
│       │   ├─ SupabaseStorageClient.kt
│       │   └─ dto
│       │       └─ SignedUploadResponse.kt
│       ├─ event
│       │   ├─ amqp
│       │   │   └─ AmqpEventPublisher.kt
│       │   └─ redis
│       │       └─ RedisEventPublisher.kt
│       ├─ persistence
│       │   ├─ comment
│       │   │   ├─ CommentEntity.kt
│       │   │   ├─ CommentJpaRepository.kt
│       │   │   ├─ CommentMapper.kt
│       │   │   └─ CommentPersistenceAdapter.kt
│       │   ├─ file
│       │   │   ├─ FileEntity.kt
│       │   │   ├─ FileJpaRepository.kt
│       │   │   ├─ FileMapper.kt
│       │   │   └─ FilePersistenceAdapter.kt
│       │   ├─ outbox
│       │   │   ├─ OutboxEventEntity.kt
│       │   │   ├─ OutboxJpaRepository.kt
│       │   │   └─ OutboxPersistenceAdapter.kt
│       │   └─ post
│       │       ├─ PostEntity.kt
│       │       ├─ PostJpaRepository.kt
│       │       ├─ PostMapper.kt
│       │       ├─ PostQueryDslAdapter.kt
│       │       └─ PostRepositoryAdapter.kt
│       ├─ redis
│       │   └─ MemberRevocationRedisAdapter.kt  (refuses withdrawn members)
│       └─ storage
│           ├─ S3StorageAdapter.kt
│           └─ SupabaseStorageAdapter.kt
│
├─ application
│   ├─ model
│   │   ├─ FileInfo.kt
│   │   ├─ OutboxEvent.kt
│   │   ├─ Page.kt
│   │   ├─ PresignCommand.kt
│   │   ├─ PresignResult.kt
│   │   ├─ StoredObjectHead.kt
│   │   └─ UploadInstructions.kt
│   ├─ port
│   │   ├─ in
│   │   │   ├─ AdminPostUseCase.kt
│   │   │   ├─ BoardQueryUseCase.kt
│   │   │   ├─ CommentUseCase.kt
│   │   │   ├─ FileUseCase.kt
│   │   │   └─ PostUseCase.kt
│   │   └─ out
│   │       ├─ CommentCommandPort.kt
│   │       ├─ CommentQueryPort.kt
│   │       ├─ EventStreamPort.kt
│   │       ├─ MemberPort.kt
│   │       ├─ OutboxPort.kt
│   │       ├─ PostCommandPort.kt
│   │       ├─ PostQueryPort.kt
│   │       ├─ PostReadPort.kt
│   │       └─ file
│   │           ├─ FileCommandPort.kt
│   │           ├─ FileQueryPort.kt
│   │           └─ FileStoragePort.kt
│   └─ service
│       ├─ BoardQueryService.kt
│       ├─ comment
│       │   └─ CommentService.kt
│       ├─ file
│       │   └─ FileService.kt
│       ├─ outbox
│       │   └─ OutboxRelayService.kt
│       └─ post
│           ├─ AdminPostService.kt
│           └─ PostService.kt
│
├─ domain
│   └─ model
│       ├─ BoardText.kt
│       ├─ Comment.kt
│       ├─ File.kt
│       ├─ FileStatus.kt
│       ├─ FileType.kt
│       ├─ Post.kt
│       ├─ RelatedType.kt
│       └─ StorageProvider.kt
│
└─ infrastructure
    ├─ config
    │   ├─ BoardModuleConfig.kt
    │   ├─ BrokerConfig.kt
    │   ├─ OpenApiConfig.kt
    │   ├─ OutboxProperties.kt
    │   └─ QueryDslConfig.kt
    └─ storage
        ├─ StorageConfig.kt
        ├─ StorageOffFilter.kt
        └─ StorageProperties.kt
