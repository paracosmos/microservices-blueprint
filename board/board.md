com.matoo.board
├─ BoardApplication.kt
│
├─ adapter
│   ├─ in
│   │   ├─ cli
│   │   │   └─ Command.kt
│   │   ├─ event
│   │   │   ├─ BoardRedisEventListener.kt
│   │   │   ├─ BoardSearchRedisListener.kt
│   │   │   ├─ MemberChangedHandler.kt
│   │   │   └─ PostChangedHandler.kt
│   │   ├─ ops
│   │   │   └─ OpsController.kt
│   │   ├─ scheduler
│   │   │   └─ PendingFileSweepRunner.kt
│   │   └─ web
│   │       ├─ AdminCommentController.kt
│   │       ├─ AdminContentAuditController.kt
│   │       ├─ AdminFileController.kt
│   │       ├─ AdminPostController.kt
│   │       ├─ BoardFileController.kt
│   │       ├─ LikeController.kt
│   │       ├─ PostCacheFilter.kt
│   │       ├─ PostController.kt
│   │       └─ dto
│   │           ├─ AdminCommentResponse.kt
│   │           ├─ AdminFileResponse.kt
│   │           ├─ AdminPostResponses.kt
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
│       │   └─ amqp
│       ├─ persistence
│       │   ├─ author
│       │   │   ├─ AuthorProfilePersistenceAdapter.kt
│       │   │   ├─ MemberProfileEntity.kt
│       │   │   └─ MemberProfileJpaRepository.kt
│       │   ├─ comment
│       │   │   ├─ AdminCommentPersistenceAdapter.kt
│       │   │   ├─ CommentEntity.kt
│       │   │   ├─ CommentJpaRepository.kt
│       │   │   ├─ CommentMapper.kt
│       │   │   └─ CommentPersistenceAdapter.kt
│       │   ├─ file
│       │   │   ├─ AdminFilePersistenceAdapter.kt
│       │   │   ├─ FileEntity.kt
│       │   │   ├─ FileJpaRepository.kt
│       │   │   ├─ FileMapper.kt
│       │   │   └─ FilePersistenceAdapter.kt
│       │   ├─ like
│       │   │   ├─ PostLikeEntity.kt
│       │   │   ├─ PostLikeJpaRepository.kt
│       │   │   └─ PostLikePersistenceAdapter.kt
│       │   ├─ outbox
│       │   ├─ report
│       │   │   └─ PostReportPersistenceAdapter.kt
│       │   └─ post
│       │       ├─ AdminPostPersistenceAdapter.kt
│       │       ├─ PostEntity.kt
│       │       ├─ PostJpaRepository.kt
│       │       ├─ PostMapper.kt
│       │       ├─ PostQueryDslAdapter.kt
│       │       ├─ PostRowLock.kt
│       │       └─ PostRepositoryAdapter.kt
│       ├─ redis
│       │   └─ MemberRevocationRedisAdapter.kt
│       ├─ search
│       │   ├─ DisabledPostSearch.kt
│       │   └─ OpenSearchAdapter.kt
│       └─ storage
│           ├─ GuardedFileStorage.kt
│           ├─ S3StorageAdapter.kt
│           └─ SupabaseStorageAdapter.kt
│
├─ application
│   ├─ model
│   │   ├─ AdminComment.kt
│   │   ├─ AdminFile.kt
│   │   ├─ AdminPost.kt
│   │   ├─ AuthorSnapshot.kt
│   │   ├─ FileInfo.kt
│   │   ├─ InvalidSnapshotException.kt
│   │   ├─ Page.kt
│   │   ├─ PostView.kt
│   │   ├─ PresignCommand.kt
│   │   ├─ PresignResult.kt
│   │   ├─ StoredObjectHead.kt
│   │   └─ UploadInstructions.kt
│   ├─ port
│   │   ├─ in
│   │   │   ├─ AdminCommentUseCase.kt
│   │   │   ├─ AdminFileUseCase.kt
│   │   │   ├─ AdminPostUseCase.kt
│   │   │   ├─ AuthorUseCase.kt
│   │   │   ├─ BoardQueryUseCase.kt
│   │   │   ├─ CommentUseCase.kt
│   │   │   ├─ ContentAuditUseCase.kt
│   │   │   ├─ FileUseCase.kt
│   │   │   ├─ PostIndexUseCase.kt
│   │   │   ├─ PostLikeUseCase.kt
│   │   │   ├─ PostSearchUseCase.kt
│   │   │   └─ PostUseCase.kt
│   │   └─ out
│   │       ├─ AdminCommentPort.kt
│   │       ├─ AdminPostPort.kt
│   │       ├─ AuthorProfilePort.kt
│   │       ├─ CommentCommandPort.kt
│   │       ├─ CommentLoadPort.kt
│   │       ├─ MemberPort.kt
│   │       ├─ PostCommandPort.kt
│   │       ├─ PostLikePort.kt
│   │       ├─ PostLoadPort.kt
│   │       ├─ PostReadPort.kt
│   │       ├─ PostSearchPort.kt
│   │       └─ file
│   │           ├─ AdminFilePort.kt
│   │           ├─ FileCommandPort.kt
│   │           ├─ FileQueryPort.kt
│   │           └─ FileStoragePort.kt
│   └─ service
│       ├─ AuthorService.kt
│       ├─ BoardQueryService.kt
│       ├─ ContentAuditService.kt
│       ├─ comment
│       │   ├─ AdminCommentService.kt
│       │   └─ CommentService.kt
│       ├─ file
│       │   ├─ AdminFileService.kt
│       │   └─ FileService.kt
│       ├─ outbox
│       ├─ post
│       │   ├─ AdminPostService.kt
│       │   ├─ PostEvents.kt
│       │   ├─ PostLikeService.kt
│       │   └─ PostService.kt
│       └─ search
│           └─ PostSearchService.kt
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
    │   └─ QueryDslConfig.kt
    ├─ search
    │   ├─ SearchConfig.kt
    │   └─ SearchProperties.kt
    └─ storage
        ├─ StorageConfig.kt
        ├─ StorageOffFilter.kt
        └─ StorageProperties.kt
