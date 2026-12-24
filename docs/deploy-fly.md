# fly.io deployment runbook

## Layout

| App | Exposure | Contents | Machine policy |
|---|---|---|---|
| `matoo-edge` | Public (`https://matoo-edge.fly.dev`) | Envoy: routing, JWT verification, `x-user-id` injection, CORS (`deploy/envoy`) | Stops when idle, starts on request |
| `matoo-user` | Private (Flycast `matoo-user.flycast`) | REST :80 (members, sign-in, tokens, JWKS), event consumer (RabbitMQ) | One always on (keeps the consumer running) |
| `matoo-board` | Private (Flycast `matoo-board.flycast`) | REST :80 | Stops when idle |

- Region: `nrt` (Tokyo). fly has no Seoul region.
- Machines: one `shared-cpu-1x` per app (`--ha=false`), 256MB each.
- Images: user and board are GraalVM native images built from `deploy/docker/Dockerfile` (target `native`). The edge uses `deploy/envoy/Dockerfile` (the official distroless Envoy image plus the rendered config). The GitHub Actions workflow `fly` builds the images, tests them, and deploys those same images with `fly deploy --image` (see "Image build" below).
- The layout matches local and K8s (Envoy + user + board).
- Trade-off (cost): a single edge machine is a single point of failure. On K8s, Envoy Gateway can run replicas.

## Image mode: native only for fly

| | |
|---|---|
| Standard | Build once, test that artifact, deploy the same artifact |
| This repository | Local builds (compose, minikube, Jenkins) are JVM images; fly gets GraalVM native images |
| Why | GraalVM is used for one reason: the services fit 256MB fly machines (the JVM dies of OOM in 256MB). A native build needs about 10.5GB and 10 to 15 minutes, too heavy for every local build |
| How the gap is covered | The fly workflow tests the native images it built (`scripts/e2e/images.sh`, 256MB limit, behind Envoy) and deploys exactly those images. A native-only fault (a missing reflection hint) fails there, before the deploy |

`FLY_IMAGE_MODE` switches fly to the JVM in one place: the repository variable or the workflow input (`.env.prod` for a local deploy). It sets the Dockerfile target and the machine memory together:

| `FLY_IMAGE_MODE` | Image | Machine memory | Telemetry |
|---|---|---|---|
| `native` (default) | GraalVM native, `-Os`, heap `-Xmx64m` | 256MB | direct (Alloy does not fit next to it) |
| `jvm` | Spring Boot jar on a JRE | 512MB | Alloy sidecar |

To drop GraalVM entirely, set the repository variable `FLY_IMAGE_MODE=jvm`. Nothing else changes; local builds are JVM already.

## Startup in 256MB

In a local Docker 256MB limit the native images start in under a second. On a fly 256MB machine they start in minutes: the machine's kernel shares the 256MB, so the code pages of the binary cannot all stay in memory and are read from disk again and again.

| Measured on fly (shared-cpu-1x, nrt) | board | user |
|---|---|---|
| 256MB, default build (2026-12-10 morning) | 96 to 104 s | did not finish within 5 minutes |
| 256MB, `-Os` build and `-Xmx64m` heap (2026-12-10 evening) | 50 s | 226 s |
| 512MB (reference) | 8 s | |

- Decision: 256MB native, startup time accepted. The services only need to serve once started. The health checks wait 180 s (`grace_period`), and `fly deploy` waits up to 10 minutes.
- board stops when idle. The request that wakes it waits: the edge retries board for up to 150 s (`ENVOY_BOARD_TIMEOUT`). Reads retry on 502/503 and refused connections; writes retry only when board never got them, so a write that wakes board can get Fly Proxy's 502/503 and the client retries it.
- Limit (trial account): fly stops every machine after 5 minutes on a trial account. user then serves for about 80 s per 5 minutes before it is stopped and starts again. Add a payment method to lift the limit; then user stays up.
- With the Alloy sidecar in the same 256MB machine, board had not started after 5 minutes. Native mode therefore sends telemetry directly (`FLY_TELEMETRY` is overridden), and a machine left from sidecar mode is replaced on the next deploy.

## Image build

GraalVM does not cross-compile. fly runs linux/amd64, so the build must run on an amd64 machine.

- An emulated build on Apple Silicon fails. It spent 72% of 24 minutes in GC until the GraalVM watchdog stopped the build for "no progress" (2026-12-09).
- fly's remote builder has about 4GB of memory, too little for a native build (peak about 10.5GB with `-Os`; up to 14GB with a 12GB heap).
- Decision (an exception to building locally): the fly images are built on a GitHub Actions standard runner (amd64, 16GB). It is free for a public repository.

Workflow `.github/workflows/fly.yml` (Actions > fly > Run workflow):

1. build: user and board in parallel, `linux/amd64`, the image mode's Dockerfile target. Native: about 10 to 15 minutes each; JVM: about 3 minutes
2. test: `scripts/e2e/images.sh` runs both images with the memory fly gives them (native 256m: user 83MiB, board 55MiB), behind Envoy, and runs the smoke test
3. deploy (unless turned off): writes `.env.prod` from the `ENV_PROD` secret and runs `scripts/fly/deploy.sh` with `SKIP_BUILD=1`, then the smoke test against `https://<prefix>-edge.fly.dev` (with mail on, it needs the optional secret `SMOKE_EMAIL`, runbook 3-5c)

The images are kept as run artifacts for 7 days. To deploy them from your own machine instead: `scripts/fly/load-images.sh <run-id>`, then `TAG=<tag> SKIP_BUILD=1 scripts/fly/deploy.sh`.

## Prerequisites

1. `brew install flyctl`, then `fly auth login`. To deploy to a fly account other than the Rust services' account, put that account's `fly tokens create org` value in `FLY_API_TOKEN` in `.env.prod`, quoted. The script uses that token instead of the signed-in account (since 2026-12-10 the Rust and Kotlin repositories use separate fly accounts, because of the trial's three-machine limit)
2. Two Supabase projects (user, board) in the Tokyo region. Session pooler (5432) connection details.
3. A free Redis Cloud database (Tokyo recommended). It holds sessions, sign-in counts, and recovery and password reset codes.
4. A free CloudAMQP instance (Seoul or Tokyo). Its AMQP URL (`AMQP_URL`) is the event broker.
5. `cat .env.prod.sample deploy/fly/env.sample > .env.prod`, then fill it in. `.env.prod` and `.keys/` are not committed.

The shared settings are listed once, in `.env.prod.sample`, the same file in the Rust repository; `deploy/fly/env.sample` adds what only fly.io needs. Only the value of `FLY_APP_PREFIX` differs. `scripts/fly/deploy.sh` turns them into each service's environment, with the Rust services' names (`scripts/lib/spring-env.sh`), and puts them in fly secrets.

| `.env.prod` (same as Rust) | What the service receives |
|---|---|
| `USER_DATABASE_URL`, `BOARD_DATABASE_URL` (`postgres://`) | `APP__DATABASE__URL`, with `currentSchema=<prefix>_user` or `<prefix>_board` added |
| `REDIS_URL` | `APP__EVENTS__REDIS__URL` |
| `EVENTS_PROVIDER` (`rabbitmq` by default, or `redis`) | `APP__EVENTS__PROVIDER` |
| `AMQP_URL` (`amqps://`) | `APP__EVENTS__AMQP__URL`, split into `spring.rabbitmq.*` by `AppEnvironment`; required with `rabbitmq` |
| `APP__AUTH__JWT__PRIVATE_KEY_PEM` (optional, one line with `\n`) | As it is. Empty: generated once in `.keys/` (`scripts/gen-jwt-keys.sh`, the same script as Rust). Set it for the workflow, where `.keys/` does not persist, or every deploy signs everyone out |
| `APP__AUTH__OAUTH__GOOGLE__*`, `APP__AUTH__OAUTH__GITHUB__*` | As they are (user) |
| `OTLP_ENDPOINT`, `OTLP_AUTHORIZATION` | Sidecar: `GRAFANA_OTLP_*` for Alloy only. Direct: `APP__TELEMETRY__OTLP__*`. Sampling 1.0 |
| `OPENSEARCH_URL` | `APP__TELEMETRY__LOG__OPENSEARCH__URL`, retention 3 days |
| (from the keys above) | `APP__TELEMETRY__LOG__SINK`: stdout, plus otlp and opensearch when set |
| `SENTRY_DSN` | `APP__TELEMETRY__SENTRY__DSN` |
| `APP__MAIL__*` (runbook 3-5a), `RESEND_API_KEY`, `GMAIL_*`, `SES_FROM`, `AWS_SES_*`, `APP__NOTIFICATION__POST_URL_BASE` | As they are (user) |
| `APP__PUSH__ENABLED`, `APP__PUSH__SUBJECT`, `VAPID_*` | As they are (user) |
| `APP__STORAGE__*`, `APP__SEARCH__*` | As they are (board) |
| `USER_STORAGE__*` | `APP__STORAGE__*` (user: uploaded profile photos) |
| `APP__ADMIN__JOB_TOKEN` | As it is (user and board: the internal operations API) |

- The services read `APP_PROFILE`, `APP__DATABASE__URL` and `APP__EVENTS__REDIS__URL` themselves (`core/.../support/env/AppEnvironment.kt`), as the Rust services do. Without `APP_PROFILE` a service does not start.
- A feature only one runtime has keeps its keys in both files, behind a flag that is off by default. Mail and web push go to user in both; the SES keys are not used to send by either yet.
- Sign-in with Google and GitHub is off unless `APP__AUTH__OAUTH__<PROVIDER>__ENABLED=true`; a disabled provider answers 404. An enabled provider with a missing key stops user at startup.
- The flags, and the storage provider, are read at runtime, not as bean conditions: a native image fixes bean conditions at build time.
- With separate schemas, this repository can share the Rust services' databases.

## Deploy

The usual path is the workflow above. The script works from your own machine too (an amd64 machine with 12GB or more for a native build):

```sh
scripts/fly/deploy.sh                          # amd64 build -> secrets -> deploy user, board, edge
scripts/fly/deploy.sh edge                     # one app only
TAG=<tag> SKIP_BUILD=1 scripts/fly/deploy.sh   # deploy prebuilt images as built
```

What the script does:

1. `fly apps create` if the app does not exist. Images are pushed as `registry.fly.io/<app>:<tag>` and deployed with `fly deploy --image`
2. Converts the `.env.prod` keys as in the table above and runs `fly secrets import --stage` per service (applied on the next deploy). Empty values are skipped
3. user and board get private addresses only, with `--no-public-ips --flycast`, and the machine memory of the image mode (`--vm-memory`). Flyway runs the database migrations when each service starts
4. With `FLY_TELEMETRY=sidecar` (the default when `OTLP_ENDPOINT` is set), user and board run as multi-container Machines with Grafana Alloy (`deploy/fly/alloy/config.alloy`); see Observability
5. The edge renders its Envoy config with `scripts/envoy/render.sh`. The upstreams are `<prefix>-user.flycast` and `<prefix>-board.flycast`, CORS comes from `CORS_ALLOWED_ORIGINS`. The config is baked into the image and deployed. COMPROMISE: with `EDGE_CLIENT_SECRET` set (per-user rate limits behind a front end, [runbook](runbook.md)), that secret is plain text in the edge image, since a static Envoy config cannot read the environment; only the fly organization can pull the image. user publishes the public key as JWKS, so the edge holds no signing key

## Scheduled purge

fly.io has no CronJob, so `.github/workflows/purge-withdrawn.yml` deletes members past the withdrawal retention every day (runbook 3-5). It uses the same `ENV_PROD` secret as the image workflow, with `FLY_API_TOKEN` and `APP__ADMIN__JOB_TOKEN` set:

```sh
gh secret set ENV_PROD < .env.prod
```

COMPROMISE: one secret carries every fly setting, so the repository's settings stay one file. A tighter setup keeps only an app-scoped token (`fly tokens create deploy -a <prefix>-user`) and the job token as separate secrets.

## Check

```sh
EDGE=https://matoo-edge.fly.dev scripts/e2e/smoke.sh
fly logs -a matoo-user
```

## Verification status

2026-12-10, through the workflow (native, 256MB, commit 3ecd4bd):

- build and test jobs passed: the native images ran in 256m behind Envoy and passed every smoke check (user 83MiB, board 55MiB).
- On fly, user started in 226 s and board in 50 s; the JWKS and the board list answered through the edge. The full smoke test did not pass, because the trial account stopped user after 5 minutes (sign-up got 504 while it restarted).
- JVM mode (512MB) through the workflow: build and test passed (user 430MiB, board 369MiB of 512MiB); on fly, board started in 19 s and user did not finish within the trial's 5 minutes.
- Every machine was stopped after each run (`fly machine list`).
- Earlier (commit bdd2788, native at 512MB with the Alloy sidecar): all 14 smoke checks passed, and Alloy's own metrics showed every span and log record sent to Grafana Cloud.
- Database: the same Supabase projects as the Rust repository, with separate schemas (`matoo_user`, `matoo_board`).

## Observability

The same telemetry modes as the Rust repository (`FLY_TELEMETRY` in `.env.prod`):

- `sidecar` (default, JVM mode only): Grafana Alloy runs in the same Machine as user and board (fly multi-container Machines, experimental). The service sends OTLP to `127.0.0.1:4318`; Alloy batches, retries and forwards to Grafana Cloud, and only Alloy holds the Grafana credentials. Alloy takes about 95 seconds to accept OTLP after a cold start; telemetry sent before that is dropped (stdout logs stay in `fly logs`).
- `direct`: the service sends to Grafana Cloud itself.
- Logs: stdout JSON (`LogstashEncoder`), read with `fly logs`. The otlp sink sends every log record to Grafana Cloud, linked to its trace by trace id; the opensearch sink ships them with the `_bulk` API to daily indices `logs-<service>-yyyy.MM.dd` (`core/.../telemetry/`).
- Traces: with `OTLP_ENDPOINT` set, every request is traced (sampling 1.0) and sent over OTLP/HTTP.
- Errors: with `SENTRY_DSN` set, ERROR log events go to Sentry.

## Known limits

- CloudAMQP's free plan (Loyal Lemming) runs LavinMQ, not RabbitMQ: AMQP 0-9-1 with TLS, but no quorum queues, so the fly profile sets `events.amqp.queue-type: classic`. Limits: 40 connections, 200 queues, 20,000 queued messages and 2 million messages a month ([pricing](https://www.cloudamqp.com/pricing)). Each user and board machine holds one connection (Spring AMQP's cached connection), and the topology uses two queues per consumer group plus a dead-letter queue per stream, eight in all (`board.events` for user and for board's search indexer, `user.events` for board). A RabbitMQ plan only changes the URL and the queue type.
- Each consumer declares its queues: user's for `board.events`, board's for `user.events`, and with search on, board's indexer's for `board.events`. Until a consumer has run once, the broker returns the other service's events as unroutable and they wait in that service's outbox (no loss; a warning each second). board stops when idle; member events then wait in its queue and apply when it starts. Switching a running system from Redis Streams does not move entries still pending in the old stream: let user drain them first, or keep `EVENTS_PROVIDER=redis`.
- The free Redis Cloud plan has no TLS (a trade-off). Turn TLS on after moving to a paid plan or ElastiCache.
- The Supabase connection uses `sslmode=require` (encrypted, certificate not verified).
- board has a cold-start delay on the first request (about 50 s in 256MB); the edge waits for it.
- In 256MB user takes about 4 minutes to start. See "Startup in 256MB" above.
