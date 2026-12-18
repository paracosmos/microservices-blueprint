# Learning DDD and design patterns from this code

This guide maps domain-driven design (DDD) concepts and design patterns to the places where this repository already uses them. It lists only what the code does today. A pattern the code does not need is named as absent, not added for the sake of a demonstration. Where the code differs from the textbook form, the guide says how and why.

The [Rust repository](https://github.com/paracosmos/microservices-blueprint-rust) implements the same services with the same deploy settings (`.env.prod` keys) and has the same guide (`docs/learn-ddd-patterns.md`). Section 4 here compares the two where they solve a problem differently.

Paths are relative to the repository root. Source paths are shortened: `board/…/domain/model/Post.kt` stands for `board/src/main/kotlin/com/matoo/board/domain/model/Post.kt`, and the same for `user/…` and `core/…`. `user/auth/…` stands for `user/auth/src/main/kotlin/com/matoo/auth/`. Line numbers are left out because they change.

## 1. Reading order

| Step | Read | You learn |
|---|---|---|
| 1 | [AGENTS.md](../AGENTS.md), then `core/src/testFixtures/kotlin/com/matoo/core/arch/HexagonalArchRules.kt` | Layers and the dependency rule (hexagonal architecture), checked by ArchUnit |
| 2 | `board/…/domain/model/Post.kt`, `user/…/domain/model/user/User.kt` | Entities and aggregates with behavior |
| 3 | `board/…/application/service/post/PostService.kt`, `board/…/application/service/BoardQueryService.kt` | Application services, repositories as ports, CQRS |
| 4 | `core/…/event/outbox/`, `core/…/event/outbox/EventPublishers.kt` | Transactional outbox, adapters, strategy chosen by configuration |
| 5 | `user/contracts/`, `board/…/adapter/in/event/MemberChangedHandler.kt`, `board/…/application/service/AuthorService.kt`, `board/…/adapter/out/persistence/author/AuthorProfilePersistenceAdapter.kt` | Published language, event-carried state transfer, translation at the boundary, idempotent consumers |
| 6 | `board/…/application/service/search/PostSearchService.kt` | A read model kept as a projection |
| 7 | `user/auth/…/application/port/out/OAuthStrategyPort.kt`, `user/auth/…/adapter/out/oauth/` | Strategy for sign-in providers (section 4) |

## 2. DDD

### 2.1 Strategic design

| Concept | Where | Note |
|---|---|---|
| Bounded context[^evans] | Modules `user` and `board`, each with its own database | A service is one context |
| Module that can be split out | `user/auth` | Talks to user only through its ports (`user/auth/…/application/port/out/`) |
| Published language[^evans] | `user/contracts`, `board/contracts` | Event names and payloads that other services consume |
| Translation at the boundary | `board/…/adapter/in/event/MemberChangedHandler.kt` | Turns user's `MemberChangedEvent` into board's own `AuthorSnapshot` and rejects events from another source. This is a small form of an anticorruption layer[^evans]. The translation is partial: `AuthorSnapshot` keeps user's `MemberStatus` enum (section 5) |
| Context relationship | board consumes user's events; user consumes board's `board.comment.created` | Each service exposes an open host service with a published language (its `contracts`)[^evans]. Whether the teams work as customer/supplier is an organizational question the code cannot show |

### 2.2 Tactical design

| Concept | Where | Note |
|---|---|---|
| Aggregate with behavior[^evans] | `User` (`user/…/domain/model/user/User.kt`): `registerLocal`, `registerOAuth`, `linkOAuth`, `verifyEmail`, and the check `canUnlink` | Sign-up and provider linking go through these methods, which keep rules such as "sign-up never overwrites an existing local password". Other changes of a member (withdrawal, restore, nickname, password change and reset) are conditional updates in `UserCommandPort` (section 5) |
| Aggregate | `Post` (`Post.create`, `editBy`, `assertOwnedBy`) and `Comment` are separate; a comment holds its post id | Small aggregates; a comment refers to its post by id, as Vernon recommends[^vernon-agg] |
| Value rules | `Nickname` (`user/…/domain/model/user/Nickname.kt`), `BoardText` (`board/…/domain/model/BoardText.kt`) | Checked in the domain, but the values stay `String` (section 5) |
| Repository[^poeaa] | Ports in `application/port/out/` (for example `PostCommandPort`, `PostLoadPort`, `UserQueryPort`); JPA adapters in `adapter/out/persistence/` | The application layer owns the interface |
| Application service[^poeaa] | `application/service/` (for example `PostService`), behind use-case interfaces in `application/port/in/` | Owns the transaction (`TxExecutor`); no HTTP or SQL |
| Published events | `MemberChangedEvent`, `CommentCreatedEvent`, `PostChangedEvent` in `contracts` | `PostChangedEvent` is consumed only by board's own search indexer. See section 3 for the kinds |

## 3. Architecture and integration patterns

| Pattern | Where | Note |
|---|---|---|
| Hexagonal architecture (ports and adapters)[^hex] | Packages `domain`, `application` (`port/in`, `port/out`, `service`), `adapter` (`in`, `out`), `infrastructure` | `HexagonalArchRules.kt` fails the tests when a dependency points the wrong way or the domain uses Spring or JPA |
| CQRS[^cqrs] | `PostService`, `CommentService` (commands) and `BoardQueryService` (queries through `PostReadPort`, without the domain model) | Same database, separate models |
| Read model as a projection | `board/…/application/service/search/PostSearchService.kt`, `board/…/adapter/out/search/OpenSearchAdapter.kt` | The search index ranks; the posts shown come from the database |
| Transactional outbox[^msio-outbox] | `core/…/event/outbox/` (`OutboxPort`, `OutboxRelayService`); board writes its event with `postChanged` in `board/…/application/service/post/PostEvents.kt` | Written in the change's transaction, relayed at least once |
| Idempotent consumer[^msio-idem] | Author copy: `AuthorProfilePort.apply` (implemented in `AuthorProfilePersistenceAdapter`) stores a snapshot only if its `version` is newer. Notifications: `CommentNotificationApplicationService` claims each comment once through `NotificationDedupPort` before sending | Two techniques: a version check, and a claimed key |
| Event-carried state transfer[^fowler-ed] | `MemberChangedEvent` carries the whole public snapshot; board keeps a copy | Eventually consistent |
| Event notification[^fowler-ed] | `PostChangedEvent` carries only the post id; the reader loads the current state | |
| Circuit breaker[^breaker] | `board/…/infrastructure/search/SearchBreaker.kt` (resilience4j), used by `OpenSearchAdapter` for searches only | Count-based. A refused search answers 503 with `Retry-After` without calling the engine; the metric names match the Rust repository's own breaker (`crates/core/src/breaker.rs`). Only search has one; the reason is in [runbook.md](runbook.md) ("Circuit breaker") |

## 4. Design patterns

| Pattern | Where | Note |
|---|---|---|
| Adapter[^guru] | Most classes in `adapter/out/`, for example `OpenSearchAdapter` implements `PostSearchPort` | |
| Strategy[^guru] | Sign-in providers: `OAuthStrategyPort` with `GoogleOAuthStrategyAdapter` and `GitHubOAuthStrategyAdapter`. Broker: `EventStreamPort` (`AmqpEventPublisher` or `RedisEventPublisher`, picked by `EventPublishers.forProvider`). File storage: `FileStoragePort` (`SupabaseStorageAdapter` or `S3StorageAdapter`, picked in `StorageConfig`). Mail: `EmailSenderPort` (`ResendEmailClientAdapter` or `GmailSmtpEmailClientAdapter`, picked in `EmailConfig.emailSender`). Password hashing: Spring Security's `PasswordEncoder` (`Argon2PasswordEncoder` for new hashes, `BCryptPasswordEncoder` for verifying old ones), picked per stored hash inside `PasswordHashing` | Broker, storage and mail are chosen by configuration; their bean methods pick at run time, not with bean conditions, because a native image fixes conditions at build time. Sign-in is chosen per request by the provider in the request. Password hashing is chosen per stored hash by its prefix |
| Factory: simple factory and creation method[^factory] | `EventPublishers.forProvider` picks a publisher from configuration (simple factory); `Post.create` checks the text before the post exists[^evans] | Not the GoF Factory Method, which subclasses override |
| Decorator[^guru] | `board/…/adapter/out/storage/GuardedFileStorage.kt` | Wraps a `FileStoragePort` (`by store`) and turns an unavailable or failing store into 503 |
| Dependency injection | Spring constructor injection | |

**Sign-in providers, two forms.** Here, the step that identifies a member at Google or GitHub is a strategy: `OAuthStrategyPort` has one implementation per provider, and `OAuthClientAdapter` picks one from a map keyed by provider. The Rust repository has no such interface: each provider has its own identity function, and the sign-in handlers of both end in one shared function. Both are reasonable. This form pays off as providers are added; the Rust form keeps each provider's flow in one readable place. Password sign-in is a different flow in both repositories and is not one of these strategies.

## 5. Where the code differs from the textbook

Each item gives the standard, why the code differs, what it does, and what to take from it. Where the code states no reason, the item says so and marks its own reading as an interpretation.

1. **Value rules return `String`.**
   - Standard: a value object is its own type, so an unchecked value cannot be passed where a checked one is expected[^evans].
   - Why: not stated in the code.
   - Here: `Nickname` and `BoardText` check and normalize text but return `String`, and `Post.title` is a `String`. The Rust repository uses types (`Title`, `Nickname`).
   - Take away: the check runs in the domain either way; a type also lets the compiler prove it ran. Kotlin's `@JvmInline value class` gives that, usually without a runtime cost (it is boxed when used as a generic or interface type, and as a nullable type when it wraps a primitive or a nullable type; one wrapping a non-null `String` stays unboxed).
2. **Event names are generic (`…Changed`).**
   - Standard: a domain event names one specific business fact in the past tense, such as `PostEdited` or `MemberWithdrew`[^vernon].
   - Why: the contracts' doc comments say what the events are for: `PostChangedEvent` readers load the current state (event notification), and `MemberChangedEvent` carries the whole snapshot (event-carried state transfer)[^fowler-ed]. Why the names are generic is not stated in the code. A likely reason (an interpretation) is that consumers need the latest state, not what happened.
   - Here: `PostChangedEvent` in `board/contracts` and `MemberChangedEvent` in `user/contracts`. `CommentCreatedEvent` names a specific fact; likely (an interpretation) because its consumer (notifications) reacts to that fact.
   - Take away: tell domain events (facts inside a model) apart from integration events (messages between services).
3. **Aggregates do not record events.**
   - Standard: an aggregate raises domain events from its own methods[^vernon]; many frameworks also let it record them and publish them when it is saved.
   - Why: not stated in the code. A likely reason (an interpretation) is that the only events are integration events with a wire format, so the application service builds them and the domain stays free of that format.
   - Here: `PostService` appends the outbox row with `OutboxPort.postChanged` in the same transaction as the change. There are no in-process domain events: even board's own search indexer reads `board.post.changed` back through the broker as an integration event.
   - Take away: with only integration events, building them in the application service is enough. In-process domain events pay off once parts of the same service must react within the same process or transaction.
4. **Ids are strings.**
   - Standard: ids are often value objects too (`PostId`), so two kinds of id cannot be mixed up[^vernon].
   - Why: not stated in the code.
   - Here: `IdType` is a type alias of `String` (`core/…/constant/Types.kt`), which documents intent but does not prevent mixing.
   - Take away: a value class per id is a cheap addition once mixing ids becomes a real risk.
5. **Deleting a post also deletes its comments in one transaction.**
   - Standard: change one aggregate per transaction, and bring other aggregates up to date with eventual consistency[^vernon-agg].
   - Why: the post's soft delete and the cleanup of its comments must not commit partly (as the code comment in `PostService.delete` says).
   - Here: `PostService` deletes the post and calls `commentCommandPort.deleteByPostId` inside one `txExecutor.tx`. The Rust repository changes only the post.
   - Take away: one transaction across aggregates of the same service and database is a trade-off; it is acceptable while it stays small and both live in one database.
6. **The author copy keeps user's status type.**
   - Standard: an anticorruption layer translates into the consumer's own model, so another context's types do not spread into it[^evans].
   - Why: not stated in the code.
   - Here: `AuthorSnapshot` and `AuthorService` use `MemberStatus` from `user/contracts`. The Rust repository maps it to board's own `AuthorStatus`.
   - Take away: depending on a published contract is less harmful than depending on another service's internals, but a type of your own keeps the change in one place when the contract changes.
7. **Entities compare every field.**
   - Standard: an entity's equality comes from its identity, not its attributes[^evans][^vernon].
   - Why: not stated in the code. A likely reason (an interpretation) is that a `data class` gives copying and equality for free.
   - Here: `Post` and `Comment` are `data class`es, so `==` compares every field and two copies of the same post compare unequal after an edit.
   - Take away: to ask "is this the same entity?", compare ids, not the objects with `==`.
8. **Most member changes are repository operations.**
   - Standard: a state change is a rule of the domain model[^evans].
   - Why: not stated in the code as a design choice. A code comment in `UserApplicationService.changePassword` names one condition: "a parallel change or a withdrawal wins". A likely reason (an interpretation) is that each change is one conditional update, so the conditions in the database keep it safe under concurrent requests.
   - Here: `UserCommandPort` (`user/…/application/port/out/UserCommandPort.kt`) has `deleteById` (withdraw), `restoreWithdrawn`, `updateNickname`, `updatePassword` and `resetPassword`; `User` has no method for these. Unlinking is different: `User.canUnlink` checks it under a row lock (`lockActive`), then the port deletes the identity; the code comment says the lock makes check-then-delete atomic. Email verification uses both: sign-up and linking through a provider call `User.verifyEmail`, and the mailed link calls `UserCommandPort.verifyEmail`. The Rust repository does the same (its section 5, "Withdrawal is a repository operation").
   - Take away: a rule may live in a query's condition when concurrency requires it. Name it in the port's documentation, as here.

## 6. Patterns that are not here

- Saga: no flow across services needs to undo a finished step. Member changes spread one way and are retried.
- Event sourcing: the state is stored, not derived from events.
- Specification: the rules are few and fit in the aggregates and application services.

These are left out on purpose. Add one when a feature needs it, not to demonstrate it.

Separately, the `Idempotency-Key` header for HTTP and feature flags exist only in the Rust repository (`crates/core/src/idempotency.rs`, `crates/core/src/flags.rs`).

[^evans]: Eric Evans, *Domain-Driven Design: Tackling Complexity in the Heart of Software*, Addison-Wesley, 2003. Part II (building blocks), Part IV (strategic design).
[^vernon]: Vaughn Vernon, *Implementing Domain-Driven Design*, Addison-Wesley, 2013. Chapters 5 (entities), 8 (domain events), 10 (aggregates).
[^vernon-agg]: Vaughn Vernon, "Effective Aggregate Design", parts I to III, 2011. <https://www.dddcommunity.org/library/vernon_2011/>
[^poeaa]: Martin Fowler, *Patterns of Enterprise Application Architecture*, Addison-Wesley, 2002. Repository, Service Layer: <https://martinfowler.com/eaaCatalog/>
[^fowler-ed]: Martin Fowler, "What do you mean by 'Event-Driven'?", 2017. <https://martinfowler.com/articles/201701-event-driven.html>
[^hex]: Alistair Cockburn, "Hexagonal architecture", 2005. <https://alistair.cockburn.us/hexagonal-architecture/>
[^cqrs]: Martin Fowler, "CQRS", 2011. <https://martinfowler.com/bliki/CQRS.html>
[^msio-outbox]: Chris Richardson, "Pattern: Transactional outbox", microservices.io. <https://microservices.io/patterns/data/transactional-outbox.html>
[^msio-idem]: Chris Richardson, "Pattern: Idempotent Consumer", microservices.io. <https://microservices.io/patterns/communication-style/idempotent-consumer.html>
[^breaker]: Martin Fowler, "CircuitBreaker", 2014. <https://martinfowler.com/bliki/CircuitBreaker.html>; Michael Nygard, *Release It!*, Pragmatic Bookshelf, 2007.
[^guru]: Refactoring.Guru, "Design Patterns" (Adapter, Strategy, Decorator). <https://refactoring.guru/design-patterns>
[^factory]: Refactoring.Guru, "Factory Comparison" (simple factory, creation method, static creation method, Factory Method). <https://refactoring.guru/design-patterns/factory-comparison>
