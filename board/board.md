com.matoo.board
├─ BoardApplication.kt
│
├─ adapter
│   ├─ in
│   │   ├─ scheduler
│   │   │   └─ OutboxRelayRunner.kt
│   │   ├─ stream
│   │   └─ web
│   │       ├─ BoardController.kt
│   │       ├─ BoardFileController.kt
│   │       ├─ BoardLocalFileController.kt
│   │       ├─ BoardPublicController.kt
│   │       └─ dto
│   │           ├─ CommentCreateRequest.kt
│   │           ├─ PostCommentResponse.kt
│   │           ├─ PostCreateRequest.kt
│   │           └─ PostSummaryResponse.kt
│   │
│   └─ out
│       ├─ client
│       │   ├─ S3StorageClient.kt
│       │   ├─ SupabaseStorageClient.kt
│       │   └─ dto
│       │       └─ SignedUploadResponse.kt
│       ├─ event
│       │   ├─ kafka
│       │   └─ redis
│       │       └─ RedisEventPublisher.kt
│       ├─ persistence
│       │   ├─ comment
│       │   │   ├─ CommentEntity.kt
│       │   │   ├─ CommentJpaRepository.kt
│       │   │   ├─ CommentMapper.kt
│       │   │   └─ CommentPersistenceAdapter.kt
│       │   ├─ event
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
│       └─ storage
│           ├─ S3StorageAdapter.kt
│           └─ SupabaseStorageAdapter.kt
│
├─ application
│   ├─ model
│   │   ├─ FileInfo.kt
│   │   ├─ OutboxEvent.kt
│   │   ├─ PostSummary.kt
│   │   ├─ PostWithComments.kt
│   │   ├─ PresignCommand.kt
│   │   ├─ PresignResult.kt
│   │   ├─ StoredFile.kt
│   │   ├─ StoredObjectHead.kt
│   │   └─ UploadInstructions.kt
│   ├─ port
│   │   ├─ in
│   │   │   ├─ BoardQueryUseCase.kt
│   │   │   ├─ CommentUseCase.kt
│   │   │   ├─ FileUseCase.kt
│   │   │   └─ PostUseCase.kt
│   │   └─ out
│   │       ├─ CommentCommandPort.kt
│   │       ├─ CommentQueryPort.kt
│   │       ├─ EventStreamPort.kt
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
│           └─ PostService.kt
│
├─ domain
│   ├─ model
│   │   ├─ Comment.kt
│   │   ├─ File.kt
│   │   ├─ FileStatus.kt
│   │   ├─ FileType.kt
│   │   ├─ Post.kt
│   │   ├─ RelatedType.kt
│   │   └─ StorageProvider.kt
│   └─ service
│
└─ infrastructure
├─ config
│   ├─ BoardModuleConfig.kt
│   ├─ OpenApiConfig.kt
│   ├─ OutboxProperties.kt
│   └─ QueryDslConfig.kt
└─ storage
    ├─ S3ClientConfig.kt
    ├─ StorageConfig.kt
    ├─ StorageProperties.kt
    └─ SupabaseClientConfig.kt
