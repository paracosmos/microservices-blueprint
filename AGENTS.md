# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

> **Always read `.local/rule.md` before starting any work** — it holds repo-owner rules that override defaults (currently: do not add the `Co-Authored-By: Claude ...` footer to commits).

## What this is

`matoo-api` — a Spring Boot microservices backend written in Kotlin (reactive, WebFlux + coroutines). Two runnable services, their libraries and an Envoy edge proxy, composed as a single Gradle multi-project build (`settings.gradle.kts`).

| Module  | Package          | Port | Role |
|---------|------------------|------|------|
| `core`  | `com.matoo.core` | —    | Shared library (no bootJar) — events, ports, JWT, tracing, logging, exception handling, WebClient config |
| `auth`  | `com.matoo.auth` | —    | Library (no bootJar) packaged into `user` — login, OAuth (Google, GitHub), TOTP second factor, token issuance, JWKS |
| `user`  | `com.matoo.user` | 8082 | Users, terms, email (Resend or SMTP), web push, account recovery, password reset, email verification; hosts `auth` |
| `board` | `com.matoo.board`| 8083 | Posts, comments, file uploads (S3/Supabase), commands and queries split (command services with `PostLoadPort`, `BoardQueryService` with `PostReadPort` views), author copy (member nicknames and photos kept from user's events, Event-Carried State Transfer), post search (OpenSearch index kept from its own events, `APP__SEARCH__*`) |
| `<svc>/contracts` | `com.matoo.<svc>.contracts` | — | Library `:<svc>-contracts`: names and payloads of the events the service publishes; consumers depend on this module only |

The edge is Envoy, not an application: `deploy/envoy` (local and fly.io) and Envoy Gateway through Gateway API resources on Kubernetes (`deploy/helm/matoo/templates/gateway.yaml`). There is no service discovery server: services reach each other by platform DNS (Kubernetes Service, fly Flycast, compose service name).

`auth` stays a separate module so it can be split out again: it depends only on `core`, Redis and the `MemberPort` out-port, which `user` implements in-process (`user/.../adapter/in/auth/AuthMemberAdapter`). To make it a service again, give it a `@SpringBootApplication`, implement `MemberPort` with an HTTP client, and route `/api/v1/auth` and the JWKS to it.

## Commands

All commands run from the repo root against the multi-project build. Each module *also* contains its own standalone `gradlew` wrapper (an artifact of how modules were scaffolded) — prefer the **root** `./gradlew` so module dependencies (e.g. `:core`) resolve.

```bash
# Build everything
./gradlew build

# Build one service's runnable jar
./gradlew :user:bootJar

# Run a service with the local profile (export .env first: the services read env vars only)
set -a; . ./.env; set +a
./gradlew :user:bootRun --args="--spring.profiles.active=local"

# Run from a built jar
java -jar user/build/libs/user-0.0.1-SNAPSHOT.jar

# Tests
./gradlew test                  # all modules
./gradlew :board:test           # one module
# @PostgresTest classes run on a real PostgreSQL and are skipped without TEST_DATABASE_URL=postgres://user:password@host:port/db
./gradlew :board:test --tests "com.matoo.board.BoardApplicationTests"

# Quality gate — `./gradlew check` (and thus `build`) runs ktlint + detekt (no baseline; all
# findings resolved in-code) and the ArchUnit hexagonal rules (auth/user/board) alongside the tests.
./gradlew check
./gradlew ktlintFormat           # auto-fix new ktlint findings before committing

# Clean / housekeeping
./gradlew clean
./gradlew --stop                # stop the Gradle daemon
./gradlew clean --no-build-cache --no-configuration-cache
```

Build/configuration caching is enabled (`gradle.properties`). Toolchain: **Java 21**, Kotlin 2.5.0, Spring Boot 4.2.1. Dependency verification is on (`gradle/verification-metadata.xml`): after changing dependencies run `./gradlew --write-verification-metadata sha256 build`.

**Run locally:** start PostgreSQL, RabbitMQ, Redis and Envoy with `docker compose -f deploy/compose/dev.yml up -d --wait`, then `user` and `board` with the `local` profile. Call the API through Envoy on `localhost:8080`; `scripts/e2e/smoke.sh` checks the edge end to end. See `docs/runbook.md`.

### Profiles, environment, images

- Profiles: `local` (reads `.env`, readable logs, Swagger), `k8s`, `fly`. Logging is stdout only (`core/src/main/resources/logback-spring.xml`): pattern for `local`, JSON otherwise, so containers can run with a read-only root filesystem.
- Secrets and connection strings are environment variables. Key lists: `.env.sample` (local), `.env.prod.sample` (every deploy target: which service gets a key, whether it is required or secret), `deploy/<target>/env.sample` (what one target adds). A new deploy setting goes into `.env.prod.sample`; `scripts/ci/check-env.sh` fails when a target and the list disagree. The shared list is identical in the Rust repository. JWT keys: `scripts/gen-jwt-keys.sh`.
- Images: `deploy/docker/Dockerfile` (`--build-arg SERVICE=user|board`, distroless runtime, UID 65532), built by `scripts/ci/build-images.sh`, has two targets. `jvm` (default) is used locally, by compose, minikube and Jenkins. `native` (GraalVM, Spring AOT) is used only on fly.io, so user and board fit 256 MB machines; the `fly` GitHub Actions workflow builds it for linux/amd64 (GraalVM does not cross-compile; a native build needs about 10.5 GB), tests it with `scripts/e2e/images.sh` and deploys that image. `FLY_IMAGE_MODE=jvm` switches fly to the JVM image on 512 MB machines (`docs/deploy-fly.md`). Reflection that Spring AOT cannot see needs a `RuntimeHintsRegistrar`; after adding a library, run the `fly` workflow with deploy off to check the native image.
- Deploy: `deploy/helm/matoo` + `scripts/k8s/deploy.sh` (`docs/deploy-k8s.md`), `deploy/argocd`, `deploy/jenkins`, `deploy/fly` + `scripts/fly/deploy.sh` (`docs/deploy-fly.md`).

## Architecture

### Hexagonal (ports & adapters) per service

Every service module follows the same layered package layout — when adding a feature, replicate this structure rather than inventing a new one:

```
adapter/
  in/   web (controllers + dto), event listeners, scheduler   — drive the app
  out/  persistence (JPA entity/repo/mapper/adapter), client, cache, storage, event publishers — driven by the app
application/
  port/in   UseCase interfaces (entry points)
  port/out  Port interfaces the application needs (implemented by adapter/out)
  service   UseCase implementations (orchestration)
  model     commands / queries / results
domain/
  model     pure domain types
  service   domain logic
infrastructure/
  config    Spring @Configuration, properties, beans
```

Dependency direction: `adapter` → `application` (ports) → `domain`. Adapters implement `port/out` interfaces; controllers call `port/in` use cases. Out-adapter persistence classes map between JPA `*Entity` and domain models via `*Mapper`. `core` defines the generic base ports `CommandPort<T>` (`save`) and `QueryPort<T>` (`findById`) for loading and saving the write model; they are not the query side of CQRS.

board separates commands from queries (CQRS) in `application/`: command services (`PostService`, `CommentService`, `AdminPostService`) load the domain model through `PostLoadPort`, check its rules and save the change with its outbox event; `BoardQueryService` returns views shaped for the API (`PostView`, `CommentView`, with the author's nickname and photo joined in one query) through `PostReadPort` without the domain model and never changes state. Both read board's own database, the simplest form of CQRS; the search index is a projection in a separate store that ranks matches, while the posts shown come from the database (docs/runbook.md 3-8). A write endpoint runs the command, then reads the view it answers with; that read sees the commit only because both sides share one database (with a separate read store the view would lag behind). user stays one model per use case: CQRS fits where reads and writes differ, not everywhere.

### Authentication & request context (important cross-cutting concern)

- JWT is **RS256** from one PKCS#8 PEM key (`APP__AUTH__JWT__PRIVATE_KEY_PEM`, as in the Rust repository), issuer `blueprint-auth`, audience `blueprint`, key id `k1`, 15-minute access tokens with `role` only for admins (the same contract as the Rust repository). `auth` (inside `user`) holds the key, issues tokens and publishes the public key at `GET /.well-known/jwks.json`. Refresh tokens are opaque and live in Redis as SHA-256 hashes, rotated on every use (`RedisSessionStoreAdapter`, same keys and Lua scripts as the Rust services). Sign-in locks an email after more than `auth.sign-in.max-failures` attempts in `window-secs`.
- The edge (Envoy `jwt_authn`) verifies the `Authorization: Bearer` token against that JWKS, removes any client-sent `x-user-id` and `x-user-role`, then sets `x-user-id` from the `sub` claim and `x-user-role` from the `role` claim (admins only). Public paths (`/api/v1/auth/**`, `/api/v1/posts/**`, `/api/v1/terms/**`, `POST /api/v1/users` and the mail-code paths `/api/v1/users/{recovery,password-reset}/{request,confirm}`) accept a missing token but reject an invalid one; other `/api/**` paths require a token. Sign-in, sign-up, recovery and password reset are also rate limited per client address. Keep `deploy/envoy/envoy.yaml.tmpl` and the chart's `services.<name>.routes` (path, `public`, `perMinute`) in step.
- Admin features live in the service that owns the data, under `/api/v1/admin/**`, behind a separate `Admin*UseCase`. The controller calls `AdminGuard.requireAdmin` (core) before any lookup. The role in a token outlives a revoked one, so user also asks the database on every admin request. An admin's change is written with its audit entry in one transaction (`core/audit/AuditPort`); `admin_audit_log` is append-only in the database and holds no personal data, and a new service with an admin API copies the table's migration. A suspended member (`users.suspended_at`) keeps the account and the content, but cannot sign in, refresh, reset the password or restore; `SuspendedMemberFilter` stops the tokens still valid. A hidden post (`posts.hidden_at`) is missing for everyone but administrators, so every other read of posts filters on it. A new admin path needs a route in both edge configs (the Envoy template, and the chart's `services.<name>.routes` without `public`), and a new trusted header needs an early remove there plus a forged-header check in `scripts/e2e/smoke.sh`.
- **Downstream services trust these headers** — they do not re-validate the JWT, so they must be reachable only through the edge (NetworkPolicy on Kubernetes, Flycast without public IPs on fly). `core`'s `ReactiveContextFilter` reads `X-User-Id` and propagates it into both the reactive `Context` and SLF4J `MDC`. Header and context key names live in `core/constant/TraceConstants`.
- All routes are prefixed `/api/v1`. The edge returns 404 for any path with an `internal` segment, so internal-only controllers aren't reachable from outside.

### Inter-service communication

Three mechanisms:

1. **Synchronous HTTP** — `WebClient` calls to a plain URL from configuration (platform DNS, no load-balanced `lb://` URIs). Resilience4j (circuit breaker + retry) wraps outbound calls in `user`. `auth` no longer calls `user` over HTTP; it runs in the same process.
2. **No synchronous calls between services** — a write that needs to know whether the member withdrew or was suspended reads Redis instead: user sets `auth:deny:<member id>` on withdrawal and suspension for the access token lifetime plus a margin for the edge's clock skew (`core/constant/MemberRevocation`, the same key and lifetime as the Rust services) and deletes it on restore, recovery or the end of a suspension, and a lock per member (`auth:member-lock:<member id>`, 60 s) keeps one withdrawal, restore, recovery, password reset or administrator's change of a member at a time and answers 409 to a concurrent one; board answers 403 while the key exists and 503 when Redis does not answer, so board needs Redis with either broker. If a synchronous internal call becomes necessary, use gRPC.
3. **Asynchronous events** — **RabbitMQ** (AMQP 0-9-1) by default, or **Redis Streams** with `events.provider: redis` (`APP__EVENTS__PROVIDER`). The provider is read at run time, not with bean conditions, because a native image fixes those at build time. Each service writes its events to its own outbox table in the same transaction, and a relay (`core/event/outbox`, shared with the JPA entity in `core/event/outbox/jpa`) publishes them every `events.relay-interval-ms` and deletes published rows after `events.outbox-retention-days`. board publishes `board.events` (user consumes them for notifications); user publishes `user.events`, the member snapshots board keeps a copy of to show author nicknames (Event-Carried State Transfer, eventually consistent; docs/runbook.md 3-7). board also consumes its own `board.events` in a separate group (`board-search`) to keep the search index (`board.post.changed`, ids only: the indexer reads the current state; search reads matching ids from the engine and the posts from the database; docs/runbook.md 3-8). AMQP: `core.event.amqp.AmqpEventPublisher` publishes the envelope to the stream's topic exchange with the event type as routing key, persistent, mandatory and with publisher confirms; `core.event.amqp.AmqpEventListener` consumes `<stream>.<group>` (`board.events.user-service`, `user.events.board-service`, `board.events.board-search`) with manual acks, sends a failed event through `<stream>.<group>.retry` (60 s, `x-retry-count`) up to 5 deliveries, and rejects the rest to `<stream>.dlq` through the `<stream>.dlx` exchange (`AmqpConsumers` declares them). The names and queue arguments (`core/event/amqp/AmqpTopology`) are the same as the Rust services' (`crates/messaging/src/amqp.rs`): a broker refuses a declaration with different arguments. `events.amqp.queue-type` is `quorum` on RabbitMQ and `classic` on LavinMQ (CloudAMQP's free plan, the fly profile). Redis Streams: `core.event.redis.RedisEventPublisher` does `XADD <stream> * event <envelope JSON>` from the outbox, and `AbstractRedisEventListener` reads the other service's stream. The envelope `{eventId, eventType, version, occurredAt, source, payload}` and the stream names are shared with the Rust services. Consumers extend `core.event.AbstractTopicHandler` / implement `EventHandler<T>` and are picked by `eventType`; types without a handler are acknowledged, entries that are not events go to `<stream>.dlq` (`event` and `error` fields, capped near 10,000). An entry whose handler fails, or whose consumer stopped, stays pending; any instance claims it again after 60 s, and after 5 deliveries it goes to `<stream>.dlq` as well, the same contract as the Rust consumer (`crates/messaging/src/redis_streams.rs`). Events written before this envelope (old outbox rows) are dead-lettered after an upgrade, and the old per-topic streams are no longer read. Example flows: board publishes a comment-created event → user's `CommentCreatedHandler` sends a notification email/push; user publishes a member snapshot → board's `MemberChangedHandler` updates `member_profiles`. The stream, event types and payloads are in the publisher's contracts module (`user/contracts`, `board/contracts`), with sample JSON both repositories test against.

### Persistence

JPA + Hibernate over PostgreSQL and/or MySQL (drivers for both are on the classpath). `open-in-view` is disabled deliberately (see commit history). Schema is managed by **Flyway**; migration location is `classpath:db/migration/<service>/postgres`. Table and column names follow the Rust services' migrations; Kotlin-only columns (such as `user_identities.id`, `provider_name`, `files.related_*`) remain, so the two runtimes do not share a schema. Each service reads one `APP__DATABASE__URL` (`postgres://user:password@host:port/db`, the Rust name); `core/.../support/env/AppEnvironment.kt` turns it into the datasource, and a `currentSchema` parameter sets the schema.

Date-range filters (`from`/`to` query params, both ends inclusive) go through `DateRange.parse(from, to)` and `DateRangePredicates.within(column, range)` of `core.support.query`, which bind `column >= from 00:00` and `column < (to + 1 day) 00:00` in UTC. A bad date or `from > to` is 400, so controllers take the raw strings and add no check. Pages and search text work the same way: `PageQuery.of(page, size)`, `SearchText.parse(q)`, `Sort.parse(sort, fields, default)`, and `PageResponse.from(page, map)` for the answer. Columns without a time part (e.g. `YYYYMMDD`) and overlap, visibility or validity checks are out of scope.

JPA entities rely on the Kotlin `allopen` / `noarg` / `jpa` compiler plugins (configured in each service's `build.gradle.kts`) so `@Entity`/`@Embeddable`/`@MappedSuperclass` classes get no-arg constructors and become open.

### Transaction boundaries

Transaction boundaries live in the **application service**, never in adapters/repositories (`adapter/out/persistence/**` must not carry `@Transactional`) — this stops partial commits when a facade composes several port operations.

- **suspend services**: `@Transactional` (ThreadLocal) cannot cross a suspension point, so inject core's `TxExecutor` (`core/support/transaction`) and atomize a group of DB port calls with `tx { ... }` (read-only `readTx { ... }`). The block runs on `Dispatchers.IO`, so it may contain only non-suspend port calls; external I/O (S3/Redis/WebClient/email/push) runs outside the block. Do not swallow exceptions inside the block — a caught-then-returned exception commits.
- **non-suspend services**: declare `@Transactional` on the service method (`readOnly = true` for reads). Every current service is suspend and uses `TxExecutor`.
- The `TxExecutor` bean is created by `TxSupportConfig` from a `PlatformTransactionManager` and imported via each JPA service's `*ModuleConfig` (`@Import(TxSupportConfig::class)`). DB-less contexts (`auth`) do not import it.

### Errors

`core.support.exception.GlobalExceptionHandler` (`@ControllerAdvice`) is the shared handler — it maps validation, `WebClient`, and `ResponseStatusException` failures to RFC 7807 `ProblemDetail` responses, unwrapping upstream service error bodies (`error`/`detail`/`reason`/`message`).

## Dependency conventions

- Version catalog lives in `gradle/libs.versions.toml` (plugins + Kotlin/Spring bundles via `libs.bundles.*`). Additional pinned versions (jjwt, awssdk, web-push, springdoc, etc.) are plain properties in `gradle.properties`, referenced as `property("...")`.
- Service modules depend on `core` via `implementation(project(":core"))`. `core` re-exposes shared deps with `api(...)` so they transit to services.
- Of another service, a module may depend only on `:<svc>-contracts`; a contracts module depends on `core` alone. `core` names no service. `scripts/ci/check-core.sh` checks these rules.

## Repo conventions

- Trunk-based development: `main` is the trunk. CI (`ci.yml`) runs on every push to `main` and on every pull request; a red `main` is fixed or reverted before anything else lands. Deploys run only by hand (`fly.yml`).
  - Push straight to `main`: docs, comments, CI and tooling settings, and other small changes.
  - Use a short-lived branch and pull request (merged within a day, rebase, after review-gate and green CI): larger features, database migrations, and changes meant to be deployed.
  - `main` is protected against force-pushes and deletion, for admins too. It requires no pull request and no status check, so the rules above are a convention, not a GitHub gate.
- Do **not** add the `Co-Authored-By: Claude ...` footer to commit messages (per `.local/rule.md`).
- Each service has a `*.md` file (`user/user.md`, `board/board.md`, `user/auth/auth.md`) containing an up-to-date package tree — a quick reference for where a given class lives.
