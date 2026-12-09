com.matoo.auth
├─ adapter
│   ├─ in
│   │   └─ web
│   │       ├─ AuthController.kt
│   │       ├─ JwksController.kt
│   │       └─ dto
│   │           ├─ AuthResponse.kt
│   │           └─ OAuthRequest.kt
│   │
│   └─ out
│       ├─ jwt
│       │   └─ JwtTokenProviderAdapter.kt
│       └─ oauth
│           ├─ OAuthClientAdapter.kt
│           ├─ apple
│           │   └─ AppleOAuthStrategyAdapter.kt
│           ├─ dto
│           │   └─ OAuthDtos.kt
│           └─ google
│               └─ GoogleOAuthStrategyAdapter.kt
│
├─ application
│   ├─ model
│   │   ├─ AuthRequestModel.kt
│   │   ├─ AuthResponseModel.kt
│   │   ├─ OAuthRequestModel.kt
│   │   └─ OAuthResponseModel.kt
│   ├─ port
│   │   ├─ in
│   │   │   └─ AuthUseCase.kt
│   │   └─ out
│   │       ├─ OAuthClientPort.kt
│   │       ├─ OAuthStrategyPort.kt
│   │       ├─ TokenProviderPort.kt
│   │       └─ UserClientPort.kt
│   └─ service
│       └─ AuthApplicationService.kt
│
├─ domain
│   ├─ model
│   │   ├─ OAuthUserInfo.kt
│   │   └─ TokenPair.kt
│   └─ service
│       └─ AuthDomainService.kt
│
├─ infrastructure
    └─ config
        ├─ AuthModuleConfig.kt
        └─ client
            ├─ ExternalWebClientConfig.kt
            └─ WebClientTracingConfig.kt
