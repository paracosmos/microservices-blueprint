com.matoo.auth
├─ adapter
│   ├─ in
│   │   └─ web
│   │       ├─ AuthController.kt          signin, refresh, signout, oauth/{google,github}
│   │       ├─ JwksController.kt
│   │       └─ dto
│   │           ├─ AuthDtos.kt
│   │           └─ OAuthRequest.kt
│   │
│   └─ out
│       ├─ jwt
│       │   └─ JwtTokenProviderAdapter.kt
│       ├─ oauth
│       │   ├─ OAuthClientAdapter.kt
│       │   ├─ github
│       │   │   └─ GitHubOAuthStrategyAdapter.kt
│       │   ├─ dto
│       │   │   └─ OAuthDtos.kt
│       │   └─ google
│       │       └─ GoogleOAuthStrategyAdapter.kt
│       └─ redis
│           └─ RedisSessionStoreAdapter.kt   refresh tokens and sign-in limits
│
├─ application
│   ├─ model
│   │   └─ OAuthRequestModel.kt
│   ├─ port
│   │   ├─ in
│   │   │   └─ AuthUseCase.kt
│   │   └─ out
│   │       ├─ MemberPort.kt
│   │       ├─ OAuthClientPort.kt
│   │       ├─ OAuthStrategyPort.kt
│   │       ├─ RefreshTokenPort.kt
│   │       ├─ SignInThrottlePort.kt
│   │       └─ TokenProviderPort.kt
│   └─ service
│       └─ AuthApplicationService.kt
│
├─ domain
│   ├─ model
│   │   ├─ IssuedToken.kt
│   │   ├─ Member.kt
│   │   ├─ OAuthUserInfo.kt
│   │   └─ RotateResult.kt
│   └─ service
│       ├─ AuthDomainService.kt
│       └─ PkceVerifier.kt
│
├─ infrastructure
    └─ config
        ├─ AuthModuleConfig.kt
        ├─ AuthProperties.kt
        └─ client
            ├─ ExternalWebClientConfig.kt
            └─ WebClientTracingConfig.kt
