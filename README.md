# <img src="docs/assets/logo.svg" width="32" height="32" alt="" align="top" /> matoo-api

A Kotlin microservices backend (Spring Boot, WebFlux and coroutines): user and
board services behind an Envoy edge proxy (Gateway API and Envoy Gateway on
Kubernetes, plain Envoy on fly.io and locally). Locally and on Kubernetes the
services run as JVM images; on fly.io as GraalVM native images in 256 MB
machines (see docs/deploy-fly.md).

It is the Kotlin counterpart of
[microservices-blueprint-rust](https://github.com/paracosmos/microservices-blueprint-rust):
same edge, same deployment layout, so the two can be compared side by side.
Where the setup trades a best practice for cost, the code and docs say so and
mark it as a compromise.

**New here? Follow the [runbook](docs/runbook.md)**: local run,
images, minikube, fly.io from a fork and CI/CD, with a command to check each step.

For the contributor guide see [AGENTS.md](./AGENTS.md). Each module keeps a
package tree in its own `*.md` (`user/auth/auth.md`, `user/user.md`, `board/board.md`).

## Layout

| Path | What |
| --- | --- |
| `core` | shared library: events, ports, JWT helpers, tracing, logging, exception handling, WebClient config, object storage |
| `auth` | auth module: sign-in, OAuth, token issuance, JWKS. A library the user service runs in-process; it reaches user only through `MemberPort`, so it can become its own service again |
| `user` (:8082) | members, terms, email (Resend or SMTP), web push, account recovery, password reset, email verification; hosts the auth module |
| `board` (:8083) | posts, comments, file uploads (S3/Supabase), commands and queries split in the application layer (CQRS on one database), author nicknames and photos from a copy of user's member data kept from its events (Event-Carried State Transfer), post search from an OpenSearch index kept from board's events (optional) |
| `<svc>/contracts` | names and payloads of the events the service publishes (`:<svc>-contracts`); all that another service may depend on |
| `deploy/envoy` | edge proxy config template (fly.io, local), rendered by `scripts/envoy/render.sh` |
| `deploy/` | compose (dev, CI), Helm chart with Gateway API, fly.toml, Jenkins, Argo CD |
| `scripts/` | deploy, image build and end-to-end test scripts |
| `frontend/` | Next.js front end, a git submodule ([microservices-blueprint-frontend](https://github.com/paracosmos/microservices-blueprint-frontend)) |

## Docs

| Document | What |
| --- | --- |
| [docs/runbook.md](docs/runbook.md) | step-by-step guide: local, images, minikube, fly.io, CI/CD |
| [docs/deploy-fly.md](docs/deploy-fly.md) | fly.io layout and compromises |
| [docs/deploy-k8s.md](docs/deploy-k8s.md) | Helm chart and local Kubernetes |
| [docs/learn-ddd-patterns.md](docs/learn-ddd-patterns.md) | learning guide: where the code uses DDD and design patterns, and where it differs from the textbook |

## Choose a deploy target

The settings are the same everywhere, so pick the target that fits you. The
shared settings are listed once in `.env.prod.sample`; each target adds only
its own in `deploy/<target>/`. fly.io runs native images by default, the
others JVM images.

| Target | Cost | You need | Difficulty | Verified end to end |
| --- | --- | --- | --- | --- |
| [minikube](docs/deploy-k8s.md) | Free, on your machine | Docker, minikube, kubectl, helm | Medium | Yes |
| [fly.io](docs/deploy-fly.md) | $1 trial credit for 7 days without a card, $5 a month with one; one machine is $2.19 a month[^fly] | fly.io account, hosted PostgreSQL, Redis and RabbitMQ (free plans) | Easy: fork, one repository secret, one workflow | Yes |
| [Oracle Cloud, k3s](https://github.com/paracosmos/microservices-blueprint-rust/blob/main/docs/deploy-micro.md) | Free within Always Free[^oracle]: two 1 GB machines and one 10 Mbps load balancer | Oracle account with a card for verification, machines with k3s, a load balancer, a domain | Hard: the machines and the network are set up by hand | Not here: the Rust services run there; the JVM needs more memory than these machines have |
| AWS | Not worked out | - | - | No: a candidate for later, nothing here supports it yet |

[^fly]: [Free plan](https://docs.fly.io/about/free-plan.md), [pricing](https://docs.fly.io/about/pricing.md) (checked 2026-12-17). Details: [deploy-fly.md](docs/deploy-fly.md).
[^oracle]: [Always Free resources](https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier_topic-Always_Free_Resources.htm) (checked 2026-12-17). Oracle may reclaim idle machines.

## Tech stack

- Java 21, Kotlin 2.5, Spring Boot 4.2 (no Spring Cloud)
- Reactive web: Spring WebFlux and Kotlin coroutines
- Persistence: JPA/Hibernate over PostgreSQL, schema by Flyway at startup; board reads use QueryDSL
- Events: transactional outbox in each service's database, relayed to RabbitMQ (AMQP; Redis Streams with `events.provider: redis`, `core.event.*`); delivery is at least once, so consumers deduplicate
- Edge: Envoy verifies RS256 access tokens against user's JWKS (`/.well-known/jwks.json`)
- Images: JVM (local, Kubernetes); GraalVM native image for fly.io (Spring AOT, Native Build Tools)
- Build: Gradle multi-project, version catalog in `gradle/libs.versions.toml`, dependency verification (sha256)

## Edge

Envoy is the only public entry point. For each request it

1. drops a client-sent `x-user-id` and `x-user-role` before any filter runs,
2. answers CORS preflight for the allowed origins,
3. verifies the Bearer token (RS256, `iss`, `aud`, `exp`) and copies `sub` into `x-user-id` and `role` (admins only) into `x-user-role`;
   public paths (`/api/v1/auth/**`, `/api/v1/posts/**`, `POST /api/v1/users`, account recovery, password reset)
   accept a missing token, every other API path needs a valid one,
4. returns 404 for any `internal` path and routes the rest to user or board by DNS name.

Services trust `x-user-id` and `x-user-role` and do not re-validate the token; on Kubernetes a
NetworkPolicy lets only the edge reach them.

## Clone

The front end is a git submodule in `frontend/`. Clone with it:

```sh
git clone --recurse-submodules https://github.com/paracosmos/microservices-blueprint.git
git submodule update --init --remote   # in an existing clone; --remote takes the latest main
```

## Run

```bash
./gradlew build                                              # tests, ktlint, detekt, ArchUnit
docker compose -f deploy/compose/dev.yml up -d --wait        # PostgreSQL, RabbitMQ, Redis, Envoy (:8080)
set -a; . ./.env; set +a                                     # the services read env vars, not .env
./gradlew :user:bootRun --args=--spring.profiles.active=local
./gradlew :board:bootRun --args=--spring.profiles.active=local
scripts/e2e/smoke.sh                                         # end-to-end checks through Envoy
```

Always use the root `./gradlew` so module dependencies (e.g. `:core`) resolve.

## Configuration

Profiles: `local`, `k8s`, `fly`, chosen by `APP_PROFILE` (`application-<profile>.yml`).
Settings come from environment variables only, with the same names as the Rust
repository (see `.env.sample`); export `.env` before `bootRun`, or let compose
`env_file` pass it.

## License

[MIT](LICENSE).
