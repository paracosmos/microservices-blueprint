com.matoo.auth
├─ adapter
│   ├─ in
│   │   └─ web
│   │       ├─ AuthController.kt          signin, refresh, signout, oauth/{google,github}
│   │       ├─ JwksController.kt
│   │       ├─ LocalSignInController.kt   identities/local{,/code}: email and password sign-in for a provider account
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
│           ├─ RedisSignInMethodHoldAdapter.kt   no new sign-in methods for a while after a reset
│           └─ RedisSessionStoreAdapter.kt   refresh tokens and sign-in limits
│
├─ application
│   ├─ model
│   │   ├─ OAuthRequestModel.kt
│   │   └─ OAuthSigninRequest.kt
│   ├─ port
│   │   ├─ in
│   │   │   ├─ AuthUseCase.kt
│   │   │   └─ LocalSignInUseCase.kt
│   │   └─ out
│   │       ├─ LocalSignInPort.kt
│   │       ├─ MemberPort.kt
│   │       ├─ OAuthClientPort.kt
│   │       ├─ OAuthStrategyPort.kt
│   │       ├─ RefreshTokenPort.kt
│   │       ├─ SignInMethodHoldPort.kt
│   │       ├─ SignInThrottlePort.kt
│   │       └─ TokenProviderPort.kt
│   └─ service
│       ├─ AuthApplicationService.kt
│       ├─ LocalSignInApplicationService.kt
│       └─ SignInMethodGuard.kt
│
├─ domain
│   ├─ model
│   │   ├─ IssuedToken.kt
│   │   ├─ Member.kt
│   │   ├─ OAuthProvider.kt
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
