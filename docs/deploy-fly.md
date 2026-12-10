# fly.io deployment runbook

## Layout

| App | Exposure | Contents | Machine policy |
|---|---|---|---|
| `matoo-edge` | Public (`https://matoo-edge.fly.dev`) | Envoy: routing, JWT verification, `x-user-id` injection, CORS (`deploy/envoy`) | Stops when idle, starts on request |
| `matoo-user` | Private (Flycast `matoo-user.flycast`) | REST :80 (members, sign-in, tokens, JWKS), Redis Streams consumer | One always on (keeps the consumer running) |
| `matoo-board` | Private (Flycast `matoo-board.flycast`) | REST :80 | Stops when idle |

- Region: `nrt` (Tokyo). fly has no Seoul region.
- Machines: one `shared-cpu-1x` per app (`--ha=false`). The edge has 256MB, user and board have 512MB (see "Why not 256MB" below).
- Images: user and board are GraalVM native images that share `deploy/docker/Dockerfile` through the `SERVICE` build argument. The edge uses `deploy/envoy/Dockerfile` (the official distroless Envoy image plus the rendered config). An image is built once, pushed to the registry, and that same image is deployed with `fly deploy --image` (see "Image build" below).
- The layout matches local and K8s (Envoy + user + board).
- Trade-off (cost): a single edge machine is a single point of failure. On K8s, Envoy Gateway can run replicas.

## Why native images

On the JVM, user died of OOM while starting in a 256MB container. Even with a smaller heap, the non-heap memory (metaspace, code cache, thread stacks, Netty direct buffers) is about 220MB, so it does not fit in 256MB (measured 2026-12-09). So the services are built as Spring AOT + GraalVM native images. Measurements are under "Verification status" below.

- Trade-off (build time): native compilation takes several minutes per service and needs 12GB of memory on the build machine (OOM confirmed at 8GB). CI is slower and heavier than with JVM jars.
- Trade-off (reflection): a native image includes only the classes visible at build time. Reflection, proxies and resources must be registered by Spring AOT hints or the GraalVM reachability metadata repository. After adding a library, check again with a native build and the E2E run.

## Why not 256MB

In a local Docker 256MB limit, the native images start in 0.3 to 0.6 seconds and use 103 to 124MiB. On a fly 256MB VM, though, startup took 96 seconds. A fly machine's kernel shares the same 256MB, so the code pages of the binary (user 387MB, board 340MB) cannot all stay in memory and are read from disk again and again (measured 2026-12-10, board).

| Attempt | board startup |
|---|---|
| 256MB | 96 to 104 s |
| 256MB + 512MB swap (`swap_size_mb`) | 96 s |
| 256MB + 64MB heap (`-Xmx64m`) | 54 s |
| 256MB + size-optimized build (`-Os`, binary about 20% smaller) | 78 s |
| 512MB | 8 s |

- Trade-off (cost): user and board run with 512MB. board stops when idle and its first request waits for startup, so a startup of tens of seconds is not acceptable. 512MB costs about $1.30 more per machine per month than 256MB (estimate from the fly price list).
- `-Os` can be turned on with `NATIVE_IMAGE_EXTRA=-Os` but is off by default: it did not make 256MB work, and it slows execution.

## Image build

GraalVM does not cross-compile. fly runs linux/amd64, so the build must run on an amd64 machine.

- An emulated build on Apple Silicon fails. It spent 72% of 24 minutes in GC until the GraalVM watchdog stopped the build for "no progress" (2026-12-09).
- fly's remote builder has about 4GB of memory, too little for a native build (up to about 10GB).
- Decision (an exception to building locally): only the amd64 native image build runs on a GitHub Actions standard runner (amd64, 16GB). It is free for a public repository. The images stay as run artifacts (kept 7 days), and the deploy runs locally.

```sh
gh workflow run native-images.yml          # or push an images-<name> tag
gh run list -w native-images               # find the run id
scripts/fly/load-images.sh <run-id>        # download and docker load
TAG=<commit short sha> SKIP_BUILD=1 scripts/fly/deploy.sh
```

Build time (whole GitHub Actions job, 2026-12-09): user 11 to 14 minutes, board 12 to 13 minutes. The two services build in parallel. The native build heap is 12GB (`NATIVE_IMAGE_XMX=12g`); with an 8GB heap, board ran out of heap.

With an amd64 (Linux) machine, `scripts/fly/deploy.sh` builds and deploys locally. The build machine needs 12GB of memory or more.

## Prerequisites

1. `brew install flyctl`, then `fly auth login`. To deploy to a fly account other than the Rust services' account, put that account's `fly tokens create org` value in `FLY_API_TOKEN` in `.env.fly`, quoted. The script uses that token instead of the signed-in account (since 2026-12-10 the Rust and Kotlin repositories use separate fly accounts, because of the trial's three-machine limit)
2. Two Supabase projects (user, board) in the Tokyo region. Session pooler (5432) connection details.
3. A free Redis Cloud database (Tokyo recommended).
4. Copy `.env.fly.sample` to `.env.fly` and fill it in. `.env.fly` and `.keys/` are not committed.

`.env.fly` has the same keys, in the same order, as the Rust repository's; only `FLY_APP_PREFIX` differs. `scripts/fly/deploy.sh` turns them into each service's environment, with the Rust services' names (`scripts/lib/spring-env.sh`), and puts them in fly secrets.

| `.env.fly` (same as Rust) | What the service receives |
|---|---|
| `USER_DATABASE_URL`, `BOARD_DATABASE_URL` (`postgres://`) | `APP__DATABASE__URL`, with `currentSchema=<prefix>_user` or `<prefix>_board` added |
| `REDIS_URL` | `APP__EVENTS__REDIS__URL` |
| (none, generated in `.keys/`) | `APP__AUTH__JWT__PRIVATE_KEY_PEM` (`scripts/gen-jwt-keys.sh`, the same script as Rust) |
| `APP__AUTH__OAUTH__GOOGLE__*`, `APP__AUTH__OAUTH__APPLE__*` | As they are (user) |
| `OTLP_ENDPOINT`, `OTLP_AUTHORIZATION` | Sidecar: `GRAFANA_OTLP_*` for Alloy only. Direct: `APP__TELEMETRY__OTLP__*`. Sampling 1.0 |
| `OPENSEARCH_URL` | `APP__TELEMETRY__LOG__OPENSEARCH__URL`, retention 3 days |
| (from the keys above) | `APP__TELEMETRY__LOG__SINK`: stdout, plus otlp and opensearch when set |
| `SENTRY_DSN` | `APP__TELEMETRY__SENTRY__DSN` |
| `APP__MAIL__ENABLED`, `GMAIL_*`, `SES_FROM`, `AWS_SES_*` | As they are (user) |
| `APP__PUSH__ENABLED`, `VAPID_*` | As they are (user) |
| `APP__STORAGE__ENABLED`, `SUPABASE_SERVICE_ROLE`, `AWS_S3_*` | As they are (board) |

- The services read `APP_PROFILE`, `APP__DATABASE__URL` and `APP__EVENTS__REDIS__URL` themselves (`core/.../support/env/AppEnvironment.kt`), as the Rust services do. Without `APP_PROFILE` a service does not start.
- A feature only one runtime has keeps its keys in both files, behind a flag that is off by default. Mail, web push and file storage are implemented here only; the Rust services ignore those keys.
- Sign-in with Google and Apple is off unless `APP__AUTH__OAUTH__<PROVIDER>__ENABLED=true`; a disabled provider answers 404. An enabled provider with a missing key stops user at startup.
- The flags are read at runtime, not as bean conditions: a native image fixes bean conditions at build time.
- With separate schemas, this repository can share the Rust services' databases. The Redis stream names differ too (Rust `board.events`, this repository `comment.created`).

## Deploy

```sh
scripts/fly/deploy.sh                          # amd64 build -> secrets -> deploy user, board, edge
scripts/fly/deploy.sh edge                     # one app only
TAG=<tag> SKIP_BUILD=1 scripts/fly/deploy.sh   # deploy prebuilt images as built
```

What the script does:

1. `fly apps create` if the app does not exist. Images are pushed as `registry.fly.io/<app>:<tag>` and deployed with `fly deploy --image`
2. Converts the `.env.fly` keys as in the table above and runs `fly secrets import --stage` per service (applied on the next deploy). Empty values are skipped
3. user and board get private addresses only, with `--no-public-ips --flycast`. Flyway runs the database migrations when each service starts
4. With `FLY_TELEMETRY=sidecar` (the default when `OTLP_ENDPOINT` is set), user and board run as multi-container Machines with Grafana Alloy (`deploy/fly/alloy/config.alloy`); see Observability
5. The edge renders its Envoy config with `scripts/envoy/render.sh`. The upstreams are `<prefix>-user.flycast` and `<prefix>-board.flycast`, CORS comes from `CORS_ALLOWED_ORIGINS`. The config is baked into the image and deployed. user publishes the public key as JWKS, so the edge holds no secret

## Check

```sh
EDGE=https://matoo-edge.fly.dev scripts/e2e/smoke.sh
fly logs -a matoo-user
```

## Verification status

2026-12-10: deployed the amd64 images built on GitHub Actions (commit bdd2788) as built, with the Rust names (`APP_PROFILE`, `APP__DATABASE__URL`, `APP__EVENTS__REDIS__URL`, RS256 `APP__AUTH__JWT__PRIVATE_KEY_PEM`) and `FLY_TELEMETRY=sidecar`.

- `EDGE=https://matoo-edge.fly.dev scripts/e2e/smoke.sh`: all 14 checks passed (sign-up, sign-in, posts, comments, RSA JWKS, refresh token refused, internal path blocking).
- Alloy sidecar: its own metrics (`otelcol_exporter_sent_*` on 127.0.0.1:12345) showed the spans and log records it received from the service all sent to Grafana Cloud, none failed. Before Alloy is ready the service logs `Failed to export` to stdout; these stay out of Sentry.
- user and board at 512MB with Alloy in the same Machine: no out-of-memory restarts.
- Earlier (commit e8f5459, direct mode): Grafana Cloud showed the logs (Loki) and traces (Tempo), and Sentry the ERROR events.
- Database: the same Supabase projects as the Rust repository, with separate schemas (`matoo_user`, `matoo_board`).
- Trial account limits: at most three machines, and machines stop automatically after 5 minutes. Add a payment method to keep them running.

## Observability

The same telemetry modes as the Rust repository (`FLY_TELEMETRY` in `.env.fly`):

- `sidecar` (default): Grafana Alloy runs in the same Machine as user and board (fly multi-container Machines, experimental). The service sends OTLP to `127.0.0.1:4318`; Alloy batches, retries and forwards to Grafana Cloud, and only Alloy holds the Grafana credentials. Alloy takes about 95 seconds to accept OTLP after a cold start; telemetry sent before that is dropped (stdout logs stay in `fly logs`).
- `direct`: the service sends to Grafana Cloud itself.
- Logs: stdout JSON (`LogstashEncoder`), read with `fly logs`. The otlp sink sends every log record to Grafana Cloud, linked to its trace by trace id; the opensearch sink ships them with the `_bulk` API to daily indices `logs-<service>-yyyy.MM.dd` (`core/.../telemetry/`).
- Traces: with `OTLP_ENDPOINT` set, every request is traced (sampling 1.0) and sent over OTLP/HTTP.
- Errors: with `SENTRY_DSN` set, ERROR log events go to Sentry.

## Known limits

- The free Redis Cloud plan has no TLS (a trade-off). Turn TLS on after moving to a paid plan or ElastiCache.
- The Supabase connection uses `sslmode=require` (encrypted, certificate not verified).
- board has a cold-start delay on the first request; as a native image, shorter than on the JVM.
- The native binaries are large (270 to 390MB) and do not fit a fly 256MB machine. See "Why not 256MB" above.
