# fly.io 배포 런북

## 구성

| 앱 | 공개 여부 | 내용 | 머신 정책 |
|---|---|---|---|
| `matoo-edge` | 공개 (`https://matoo-edge.fly.dev`) | Envoy: 라우팅, JWT 검증, `x-user-id` 주입, CORS (`deploy/envoy`) | 유휴 시 정지, 요청 시 시작 |
| `matoo-user` | 사설 (Flycast `matoo-user.flycast`) | REST :80(회원, 로그인, 토큰, JWKS), Redis Streams 소비자 | 상시 1대 (소비자 유지) |
| `matoo-board` | 사설 (Flycast `matoo-board.flycast`) | REST :80 | 유휴 시 정지 |

- 리전: `nrt`(도쿄). fly에는 서울 리전이 없다.
- 머신: 앱마다 `shared-cpu-1x` 1대(`--ha=false`). edge는 256MB, user와 board는 512MB다(아래 "256MB가 아닌 이유").
- 이미지: user, board는 `deploy/docker/Dockerfile` 하나를 `SERVICE` 빌드 인자로 공유하는 GraalVM 네이티브 이미지다. edge는 `deploy/envoy/Dockerfile`(Envoy 공식 distroless 이미지 + 렌더링한 설정). 이미지는 한 번 빌드해 레지스트리에 올리고, 같은 이미지를 `fly deploy --image`로 배포한다(아래 "이미지 빌드").
- 구성은 로컬, K8s와 같다(Envoy + user + board).
- 타협(비용): edge가 1대라 단일 장애점이다. K8s는 Envoy Gateway가 복제본을 둘 수 있다.

## 왜 네이티브 이미지인가

JVM으로 실행한 user는 256MB 컨테이너에서 기동 중 OOM으로 죽었다. 힙을 줄여도 힙 밖(메타스페이스, 코드 캐시, 스레드 스택, Netty 다이렉트 버퍼)이 약 220MB라 256MB 안에 들어가지 않는다(2026-12-09 측정). 그래서 Spring AOT + GraalVM 네이티브 이미지로 빌드한다. 측정값은 아래 "검증 상태"에 있다.

- 타협(빌드 시간): 네이티브 컴파일은 서비스마다 수 분, 빌드 머신에 메모리 12GB가 필요하다(8GB에서 OOM 확인). JVM jar보다 CI가 느리고 무겁다.
- 타협(리플렉션): 네이티브 이미지는 빌드 시점에 보이는 클래스만 넣는다. 리플렉션, 프록시, 리소스는 Spring AOT 힌트나 GraalVM 도달성 메타데이터 저장소가 등록해야 한다. 새 라이브러리를 넣으면 네이티브 빌드와 E2E로 다시 확인한다.

## 256MB가 아닌 이유

네이티브 이미지는 로컬 Docker 256MB 제한에서 0.3~0.6초에 뜨고 103~124MiB를 쓴다. 그런데 fly 256MB VM에서는 기동이 96초 걸렸다. fly 머신은 커널이 같은 256MB를 나눠 쓰고, 바이너리(user 387MB, board 340MB)의 코드 페이지가 메모리에 다 올라가지 못해 디스크에서 다시 읽기를 반복한다(2026-12-10 측정, board).

| 시도 | board 기동 |
|---|---|
| 256MB | 96~104초 |
| 256MB + swap 512MB(`swap_size_mb`) | 96초 |
| 256MB + 힙 64MB(`-Xmx64m`) | 54초 |
| 256MB + 크기 최적화 빌드(`-Os`, 바이너리 약 20% 감소) | 78초 |
| 512MB | 8초 |

- 타협(비용): user와 board는 512MB로 띄운다. board는 유휴 시 정지해서 첫 요청이 기동을 기다리므로, 수십 초 기동은 받아들일 수 없다. 512MB는 256MB보다 머신당 월 약 1.3달러 비싸다(fly 가격표 기준 추정).
- `-Os`는 `NATIVE_IMAGE_EXTRA=-Os`로 켤 수 있지만 기본값은 끈 상태다. 256MB를 맞추지 못했고 실행 속도를 낮춘다.

## 이미지 빌드

GraalVM은 교차 컴파일을 하지 않는다. fly는 linux/amd64이므로 amd64 머신에서 빌드해야 한다.

- Apple Silicon에서 에뮬레이션으로 빌드하면 실패한다. 24분 동안 시간의 72%를 GC에 쓰다가 GraalVM 감시 장치가 "진행 없음"으로 빌드를 멈췄다(2026-12-09).
- fly 원격 빌더는 메모리가 약 4GB라 네이티브 빌드(최대 약 10GB)에 모자란다.
- 결정(빌드는 로컬 원칙의 예외): amd64 네이티브 이미지 빌드만 GitHub Actions 표준 러너(amd64, 16GB)에서 한다. 공개 저장소라 무료다. 이미지는 실행 결과물(artifact, 7일 보관)로 남기고, 배포는 로컬에서 한다.

```sh
gh workflow run native-images.yml          # 또는 images-<이름> 태그를 push
gh run list -w native-images               # 실행 id 확인
scripts/fly/load-images.sh <run-id>        # 내려받아 docker load
TAG=<커밋 short sha> SKIP_BUILD=1 scripts/fly/deploy.sh
```

빌드 시간(GitHub Actions 작업 전체, 2026-12-09): user 11~14분, board 12~13분. 두 서비스는 병렬로 빌드한다. 네이티브 빌드 힙은 12GB(`NATIVE_IMAGE_XMX=12g`)다. 8GB 힙에서는 board가 힙 부족으로 실패했다.

amd64 머신(Linux)이 있으면 `scripts/fly/deploy.sh`가 로컬에서 빌드부터 배포까지 한다. 빌드 머신에는 메모리 12GB 이상이 필요하다.

## 사전 준비

1. `brew install flyctl` 후 `fly auth login`. Rust 서비스와 다른 fly 계정에 배포하면 그 계정의 `fly tokens create org` 값을 `.env.fly`의 `FLY_API_TOKEN`에 넣는다. 스크립트가 로그인 계정 대신 그 토큰을 쓴다(2026-12-10부터 Rust와 Kotlin은 fly 계정을 나눠 쓴다. 트라이얼 머신 3대 한도 때문)
2. Supabase 프로젝트 2개(user, board), 리전 도쿄. Session pooler(5432) 연결 정보.
3. Redis Cloud 무료 DB(도쿄 권장).
4. `.env.fly.sample`을 `.env.fly`로 복사해 채운다. `.env.fly`와 `.keys/`는 커밋되지 않는다.

`.env.fly`의 키는 Rust 저장소와 같다. 같은 파일에서 `FLY_APP_PREFIX`만 바꾸면 된다. `scripts/fly/deploy.sh`가 그 키를 Spring이 읽는 이름으로 바꿔 fly secrets에 넣는다.

| `.env.fly` (Rust와 공통) | Spring이 받는 값 |
|---|---|
| `USER_DATABASE_URL`, `BOARD_DATABASE_URL` (`postgres://`) | `USER_DB_*`, `POST_DB_*` (JDBC URL, 사용자, 비밀번호, 스키마 `<접두사>_user`, `<접두사>_board`) |
| `REDIS_URL` | `REDIS_HOST`, `SPRING_DATA_REDIS_PORT`, `REDIS_USERNAME`, `REDIS_PASSWORD` |
| `OTLP_ENDPOINT`, `OTLP_AUTHORIZATION` | `MANAGEMENT_OTLP_TRACING_*`, `TRACING_SAMPLE_RATE` |
| `APP__AUTH__OAUTH__GOOGLE__*` | `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GOOGLE_OAUTH_REDIRECT` |
| (없음, `.keys/`에서 생성) | `JWT_*` (`scripts/gen-jwt-keys.sh`, Rust와 같은 방식) |

- 이 저장소에만 있는 키: 메일(Gmail, SES), 웹 푸시(VAPID), S3, Supabase 스토리지. Rust 서비스에 없는 기능이다.
- Rust에만 있는 키: `FLY_TELEMETRY=sidecar`(Alloy 사이드카), `OPENSEARCH_URL`, `SENTRY_DSN`, Apple 로그인. 이 저장소는 읽지 않는다.
- 스키마를 나눠 Rust 서비스와 같은 DB를 쓸 수 있다. Redis 스트림 이름도 다르다(Rust `board.events`, 이 저장소 `comment.created`).

## 배포

```sh
scripts/fly/deploy.sh                          # amd64 빌드 -> 시크릿 -> user, board, edge 배포
scripts/fly/deploy.sh edge                     # 한 앱만
TAG=<tag> SKIP_BUILD=1 scripts/fly/deploy.sh   # 미리 빌드한 이미지 그대로 배포
```

스크립트가 하는 일:

1. 앱이 없으면 `fly apps create`. 이미지는 `registry.fly.io/<앱>:<태그>`로 push하고 `fly deploy --image`로 배포한다
2. `.env.fly`의 키를 위 표대로 바꿔 서비스별로 `fly secrets import --stage`(다음 배포 때 반영). 빈 값은 넣지 않는다
3. user, board는 `--no-public-ips --flycast`로 사설 주소만 받는다. DB 마이그레이션은 서비스가 시작할 때 Flyway가 한다
4. edge는 `scripts/envoy/render.sh`로 Envoy 설정을 만든다. upstream은 `<접두사>-user.flycast`, `<접두사>-board.flycast`이고 CORS는 `CORS_ALLOWED_ORIGINS`다. 그 설정을 이미지에 넣어 배포한다. 공개키는 user가 JWKS로 내놓으므로 edge에는 비밀값이 없다

## 확인

```sh
EDGE=https://matoo-edge.fly.dev scripts/e2e/smoke.sh
fly logs -a matoo-user
```

## 검증 상태

2026-12-10, GitHub Actions에서 빌드한 amd64 이미지(커밋 8ad9d83)를 그대로 배포했다.

- `EDGE=https://matoo-edge.fly.dev scripts/e2e/smoke.sh`: 14개 모두 통과(가입, 로그인, 글, 댓글, JWT 검사, 내부 경로 차단).
- DB: Rust 저장소와 같은 Supabase 프로젝트에 스키마만 나눴다(`matoo_user`, `matoo_board`).
- 기동: board 8초, user, board 512MB. 로컬(arm64, Docker 256MB 제한) 기동은 user 0.56초, board 0.3초, 메모리는 user 103~124MiB, board 107MiB다.
- 트라이얼 계정 제약: 머신 3대까지이고, 머신은 5분 뒤 자동으로 멈춘다. 상시 운영하려면 결제 수단을 등록한다.

## 관측

- 로그: stdout JSON(`LogstashEncoder`). `fly logs`로 본다.
- 트레이스: `MANAGEMENT_OTLP_TRACING_ENDPOINT`와 `TRACING_SAMPLE_RATE`를 넣으면 OTLP/HTTP로 직접 보낸다.
- 타협(메모리): Rust 저장소처럼 Grafana Alloy 사이드카를 같은 머신에 두지 않는다. 머신 메모리를 서비스 혼자 쓰게 하고, 서비스가 Grafana Cloud로 직접 보낸다. 실제 Grafana Cloud 전송은 검증하지 않았다.

## 알려진 제약

- Redis Cloud 무료 플랜은 TLS가 없다(타협). 유료 플랜이나 ElastiCache로 옮기면 TLS를 켠다.
- Supabase 연결은 `sslmode=require`(암호화, 인증서 미검증).
- board는 첫 요청에 콜드 스타트 지연이 있다. 네이티브 이미지라 JVM보다 짧다.
- 네이티브 바이너리가 커서(270~390MB) fly 256MB 머신에 맞지 않는다. 위 "256MB가 아닌 이유".
