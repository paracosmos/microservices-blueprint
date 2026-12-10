# 운영 런북

로컬 실행, 이미지 빌드, Kubernetes, fly.io, CI/CD를 순서대로 적는다. 배포 상세는 [deploy-k8s.md](deploy-k8s.md), [deploy-fly.md](deploy-fly.md)를 본다.

## 1. 도구

| 도구 | 용도 |
|---|---|
| JDK 21 | 빌드와 실행. Gradle이 foojay로 툴체인을 받는다 |
| Docker | 로컬 DB, Redis, Envoy, 네이티브 이미지 빌드(Docker 메모리 12GB 권장, 8GB로는 실패) |
| minikube, kubectl, Helm | 4절 |
| flyctl | 5절 |
| jq, curl | `scripts/e2e/smoke.sh` |

## 2. 빌드와 테스트

```sh
./gradlew build          # 컴파일, 테스트, ktlint, detekt, ArchUnit
```

의존성을 바꾸면 검증 메타데이터를 다시 쓴다.

```sh
./gradlew --write-verification-metadata sha256 build
```

### 2-1. 프로필과 설정

| 프로필 | 쓰는 곳 | 내용 |
|---|---|---|
| `local` | 내 컴퓨터 | `.env` 파일을 읽는다. 사람이 읽는 로그, 트레이스 샘플링 1.0, Swagger |
| `k8s` | Kubernetes | JSON 로그. 값은 Secret에서 환경변수로 |
| `fly` | fly.io | JSON 로그, IPv6 바인딩(`::`, Flycast용). 값은 fly secrets에서 환경변수로 |

비밀값은 모두 환경변수다(12-Factor). 키 목록은 `.env.sample`, `.env.k8s.sample`, `.env.fly.sample`에 있다.

## 3. 로컬 실행

```sh
docker compose -f deploy/compose/dev.yml up -d --wait   # PostgreSQL, Redis, Envoy(:8080)
scripts/gen-jwt-keys.sh >> .env                         # 처음 한 번
./gradlew :user:bootRun --args=--spring.profiles.active=local
./gradlew :board:bootRun --args=--spring.profiles.active=local
EDGE=http://localhost:8080 scripts/e2e/smoke.sh
```

스키마는 각 서비스가 시작할 때 Flyway가 만든다. 서비스는 Envoy를 거쳐 부른다. 직접 부르면(8082, 8083) JWT 검증이 없고 `x-user-id`를 아무나 넣을 수 있다.

정리:

```sh
docker compose -f deploy/compose/dev.yml down -v
```

## 4. 이미지

```sh
scripts/ci/build-images.sh dev user board                 # matoo-user:dev, matoo-board:dev (localhost:5000 접두사)
REGISTRY=localhost:5000 PUSH=1 scripts/ci/build-images.sh "$(git rev-parse --short HEAD)"
```

`deploy/docker/Dockerfile`이 GraalVM 네이티브 이미지를 만들어 distroless에 담는다. 서비스마다 수 분, Docker 메모리 12GB 권장(8GB에서 OOM 확인)가 든다. 빌드 머신과 같은 아키텍처로 나온다(Apple Silicon은 arm64). GraalVM은 교차 컴파일을 하지 않고, Apple Silicon에서 amd64를 에뮬레이션으로 빌드하면 멈춘다. fly용 amd64는 GitHub Actions에서 만든다.

로컬에서 빨리 확인할 때는 Paketo 빌드팩도 된다.

```sh
./gradlew :user:bootBuildImage --imageName=matoo/user:local
```

컨테이너로 같이 띄우기:

```sh
ENVOY_USER_HOST=user ENVOY_BOARD_HOST=board \
  docker compose -f deploy/compose/dev.yml --profile app up -d --wait
```

## 5. Kubernetes와 fly.io

- minikube: [deploy-k8s.md](deploy-k8s.md). `scripts/k8s/deploy.sh`
- fly.io: [deploy-fly.md](deploy-fly.md). amd64 이미지는 GitHub Actions `native-images`로 빌드하고 `scripts/fly/load-images.sh <run-id>`로 받은 뒤 `TAG=<tag> SKIP_BUILD=1 scripts/fly/deploy.sh`로 그대로 배포한다

## 6. 로컬 CI/CD (Jenkins, Argo CD)

흐름: `git push` → Jenkins(검증, 네이티브 이미지 빌드와 push) → Argo CD(Helm 차트를 클러스터와 동기화).

### 6-1. Jenkins

```sh
docker compose -f deploy/compose/ci.yml up -d --build
docker compose -f deploy/compose/ci.yml exec jenkins cat /var/jenkins_home/secrets/initialAdminPassword
```

http://localhost:8090 접속, 위 비밀번호 입력, 추천 플러그인 설치, 새 Pipeline 작업에서 "Pipeline script from SCM", Script Path `deploy/jenkins/Jenkinsfile`.

Docker Desktop의 데몬은 맥의 `localhost:5000`을 볼 수 없다. Settings > Docker Engine의 `insecure-registries`에 `host.docker.internal:5000`을 추가한다.

### 6-2. Nexus (선택)

```sh
docker compose -f deploy/compose/ci.yml --profile nexus up -d
```

http://localhost:8091 에서 Maven proxy 저장소 그룹 `maven-public`을 확인하고, Jenkins 빌드 파라미터 `USE_NEXUS=true`로 실행한다. Gradle이 `deploy/jenkins/nexus.init.gradle.kts`로 저장소를 Nexus로 바꾼다.

### 6-3. Argo CD

```sh
kubectl create namespace argocd
kubectl apply -n argocd --server-side -f https://raw.githubusercontent.com/argoproj/argo-cd/v3.6.4/manifests/install.yaml
kubectl -n argocd rollout status deploy/argocd-server
kubectl apply -n argocd -f deploy/argocd/application.yaml
```

기대 결과: `matoo`가 `Synced`, `Healthy`. Secret은 Git에 없으므로 `scripts/k8s/deploy.sh`로 먼저 만든다.

검증 상태: Jenkins와 Argo CD 구성은 Rust 저장소에서 검증한 것을 옮겼다. 이 저장소로는 아직 돌려 보지 않았다.

## 7. 문제 해결

| 증상 | 원인 | 해결 |
|---|---|---|
| 시작 시 `Could not resolve placeholder` | 비밀값 환경변수 누락 | 샘플 파일의 키를 확인 |
| 토큰이 있는데 `401` `Jwt verification fails` | Envoy가 받아 둔 공개키와 user의 키가 다름 | `docker compose -f deploy/compose/dev.yml restart envoy`, 또는 5분(JWKS 캐시) 대기 |
| edge 경유 `503` | Envoy가 user, board에 못 붙음 | 서비스가 떠 있는지, `host.docker.internal` 동작 확인 |
| 내부 경로(`/internal/...`) `404` | 의도된 동작 | 서비스 사이 호출은 Envoy를 거치지 않는다 |
| 네이티브 이미지 실행 중 `ClassNotFoundException`, `MissingReflectionRegistrationError` | 빌드 시점에 등록되지 않은 리플렉션 | `RuntimeHintsRegistrar`로 힌트 추가 후 다시 빌드 |
| 네이티브 빌드가 `Exit code 137` | 빌드 메모리 부족 | Docker Desktop > Settings > Resources에서 메모리를 12GB로 |
| Flyway `checksum mismatch` | 이미 적용된 V 파일을 수정함 | 수정을 되돌리고 새 `V<n>__*.sql` 추가 |
