# Operations runbook

Local run, image builds, Kubernetes, fly.io and CI/CD, in order. Deployment details are in [deploy-k8s.md](deploy-k8s.md) and [deploy-fly.md](deploy-fly.md).

## 1. Tools

| Tool | Used for |
|---|---|
| JDK 21 | Build and run. Gradle fetches the toolchain through foojay |
| Docker | Local database, Redis, Envoy, native image builds (12GB Docker memory recommended; 8GB fails) |
| minikube, kubectl, Helm | Section 5 |
| flyctl | Section 5 |
| jq, curl | `scripts/e2e/smoke.sh` |

## 2. Build and test

```sh
./gradlew build          # compile, tests, ktlint, detekt, ArchUnit
```

After changing dependencies, rewrite the verification metadata.

```sh
./gradlew --write-verification-metadata sha256 build
```

### 2-1. Profiles and configuration

| Profile | Where | What |
|---|---|---|
| `local` | Your machine | Values exported from `.env`. Human-readable logs, trace sampling 1.0, Swagger |
| `k8s` | Kubernetes | JSON logs. Values come from Secrets as environment variables |
| `fly` | fly.io | JSON logs, IPv6 binding (`::`, for Flycast). Values come from fly secrets as environment variables |

Every secret is an environment variable (Twelve-Factor). The keys are listed in `.env.sample`, `.env.k8s.sample` and `.env.fly.sample`.

## 3. Run locally

```sh
docker compose -f deploy/compose/dev.yml up -d --wait   # PostgreSQL, Redis, Envoy (:8080)
set -a; . ./.env; set +a                                # export .env (APP_PROFILE=local and the rest)
eval "$(scripts/gen-jwt-keys.sh)"                       # JWT key, made once in .keys/
APP__DATABASE__URL=postgres://user:user@localhost:5432/user \
  APP__EVENTS__REDIS__URL=redis://localhost:6379 ./gradlew :user:bootRun
APP__DATABASE__URL=postgres://board:board@localhost:5432/board \
  APP__EVENTS__REDIS__URL=redis://localhost:6379 ./gradlew :board:bootRun
EDGE=http://localhost:8080 scripts/e2e/smoke.sh
```

The services read only environment variables, never a `.env` file, with the Rust services' names (`APP_PROFILE`, `APP__DATABASE__URL`, `APP__EVENTS__REDIS__URL`, `APP__AUTH__JWT__PRIVATE_KEY_PEM`), so export `.env` into the shell first, or use direnv. Each service has its own database, so set `APP__DATABASE__URL` per command.

Each service creates its schema with Flyway at startup. Call the services through Envoy. Called directly (8082, 8083), there is no JWT check and anyone can set `x-user-id`.

Clean up:

```sh
docker compose -f deploy/compose/dev.yml down -v
```

## 4. Images

```sh
scripts/ci/build-images.sh dev user board                 # matoo-user:dev, matoo-board:dev (localhost:5000 prefix)
REGISTRY=localhost:5000 PUSH=1 scripts/ci/build-images.sh "$(git rev-parse --short HEAD)"
```

`deploy/docker/Dockerfile` builds a GraalVM native image and puts it in distroless. Each service takes several minutes, and 12GB of Docker memory is recommended (OOM confirmed at 8GB). The output matches the build machine's architecture (arm64 on Apple Silicon). GraalVM does not cross-compile, and an emulated amd64 build on Apple Silicon stalls. The amd64 images for fly are built on GitHub Actions.

For a quick local check, Paketo buildpacks work too.

```sh
./gradlew :user:bootBuildImage --imageName=matoo/user:local
```

Run them together as containers:

```sh
ENVOY_USER_HOST=user ENVOY_BOARD_HOST=board \
  docker compose -f deploy/compose/dev.yml --profile app up -d --wait
```

## 5. Kubernetes and fly.io

- minikube: [deploy-k8s.md](deploy-k8s.md). `scripts/k8s/deploy.sh`
- fly.io: [deploy-fly.md](deploy-fly.md). Build the amd64 images with the GitHub Actions workflow `native-images`, fetch them with `scripts/fly/load-images.sh <run-id>`, then deploy them as built with `TAG=<tag> SKIP_BUILD=1 scripts/fly/deploy.sh`

## 6. Local CI/CD (Jenkins, Argo CD)

Flow: `git push` -> Jenkins (checks, native image build and push) -> Argo CD (syncs the Helm chart with the cluster).

### 6-1. Jenkins

```sh
docker compose -f deploy/compose/ci.yml up -d --build
docker compose -f deploy/compose/ci.yml exec jenkins cat /var/jenkins_home/secrets/initialAdminPassword
```

Open http://localhost:8090, enter the password above, install the suggested plugins, and create a Pipeline job with "Pipeline script from SCM" and Script Path `deploy/jenkins/Jenkinsfile`.

Docker Desktop's daemon cannot see the Mac's `localhost:5000`. Add `host.docker.internal:5000` to `insecure-registries` under Settings > Docker Engine.

### 6-2. Nexus (optional)

```sh
docker compose -f deploy/compose/ci.yml --profile nexus up -d
```

Check the Maven proxy repository group `maven-public` at http://localhost:8091, then run Jenkins with the build parameter `USE_NEXUS=true`. Gradle switches its repositories to Nexus through `deploy/jenkins/nexus.init.gradle.kts`.

### 6-3. Argo CD

```sh
kubectl create namespace argocd
kubectl apply -n argocd --server-side -f https://raw.githubusercontent.com/argoproj/argo-cd/v3.6.4/manifests/install.yaml
kubectl -n argocd rollout status deploy/argocd-server
kubectl apply -n argocd -f deploy/argocd/application.yaml
```

Expected: `matoo` is `Synced` and `Healthy`. Secrets are not in Git, so create them first with `scripts/k8s/deploy.sh`.

Verification status (2026-12-10): a Jenkins run on `main` passed Verify, Images and Deploy, and Argo CD synced the chart to the commit tag; the E2E smoke test passed afterwards. The Images stage builds two native images one after the other; each peaks at about 10.5 GB with `NATIVE_IMAGE_XMX=10g`. Next to minikube (about 5 GB) Docker needs 18 GB or more. With less memory the build swaps for an hour instead of failing.

## 7. Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| `Could not resolve placeholder` at start | A secret environment variable is missing | Check the keys in the sample files |
| `401` `Jwt verification fails` with a token | Envoy's cached public key differs from user's key | `docker compose -f deploy/compose/dev.yml restart envoy`, or wait 5 minutes (JWKS cache) |
| `503` through the edge | Envoy cannot reach user or board | Check that the services run and that `host.docker.internal` works |
| `404` on an internal path (`/internal/...`) | Intended | Service-to-service calls do not go through Envoy |
| `ClassNotFoundException` or `MissingReflectionRegistrationError` in a native image | Reflection not registered at build time | Add a hint with a `RuntimeHintsRegistrar` and rebuild |
| Native build ends with `Exit code 137` | Not enough build memory | Set memory to 12GB in Docker Desktop > Settings > Resources |
| Flyway `checksum mismatch` | An applied V file was edited | Revert the edit and add a new `V<n>__*.sql` |
