# fly.io 배포 런북

## 구성

| 앱 | 공개 여부 | 내용 | 머신 정책 |
|---|---|---|---|
| `matoo-edge` | 공개 (`https://matoo-edge.fly.dev`) | Envoy: 라우팅, JWT 검증, `x-user-id` 주입, CORS (`deploy/envoy`) | 유휴 시 정지, 요청 시 시작 |
| `matoo-user` | 사설 (Flycast `matoo-user.flycast`) | REST :80(회원, 로그인, 토큰, JWKS), Redis Streams 소비자 | 상시 1대 (소비자 유지) |
| `matoo-board` | 사설 (Flycast `matoo-board.flycast`) | REST :80 | 유휴 시 정지 |

- 리전: `nrt`(도쿄). fly에는 서울 리전이 없다.
- 머신: 앱마다 `shared-cpu-1x` 256MB 1대(`--ha=false`).
- 이미지: user, board는 `deploy/docker/Dockerfile` 하나를 `SERVICE` 빌드 인자로 공유하는 GraalVM 네이티브 이미지다. edge는 `deploy/envoy/Dockerfile`(Envoy 공식 distroless 이미지 + 렌더링한 설정). `fly deploy --remote-only`로 fly 원격 빌더(amd64)에서 빌드한다.
- 구성은 로컬, K8s와 같다(Envoy + user + board).
- 타협(비용): edge가 1대라 단일 장애점이다. K8s는 Envoy Gateway가 복제본을 둘 수 있다.

## 왜 네이티브 이미지인가

JVM으로 실행한 user는 256MB 컨테이너에서 기동 중 OOM으로 죽었다. 힙을 줄여도 힙 밖(메타스페이스, 코드 캐시, 스레드 스택, Netty 다이렉트 버퍼)이 약 220MB라 256MB 안에 들어가지 않는다(2026-12-09 측정). 256MB를 지키려고 Spring AOT + GraalVM 네이티브 이미지로 빌드한다. 측정값은 아래 "검증 상태"에 있다.

- 타협(빌드 시간): 네이티브 컴파일은 서비스마다 수 분, 빌드 머신에 메모리 12GB가 필요하다(8GB에서 OOM 확인). JVM jar보다 CI가 느리고 무겁다.
- 타협(리플렉션): 네이티브 이미지는 빌드 시점에 보이는 클래스만 넣는다. 리플렉션, 프록시, 리소스는 Spring AOT 힌트나 GraalVM 도달성 메타데이터 저장소가 등록해야 한다. 새 라이브러리를 넣으면 네이티브 빌드와 E2E로 다시 확인한다.

## 사전 준비

1. `brew install flyctl` 후 `fly auth login`
2. Supabase 프로젝트 2개(user, board), 리전 도쿄. Session pooler(5432) 연결 정보.
3. Redis Cloud 무료 DB(도쿄 권장).
4. `.env.fly.sample`을 `.env.fly`로 복사해 채운다. JWT 키는 `scripts/gen-jwt-keys.sh` 출력을 붙여 넣는다. `.env.fly`와 `.keys/`는 커밋되지 않는다.

## 배포

```sh
scripts/fly/deploy.sh          # 시크릿 -> user, board, edge 순서로 배포
scripts/fly/deploy.sh edge     # 한 앱만
```

스크립트가 하는 일:

1. 앱이 없으면 `fly apps create`
2. `.env.fly`의 키를 서비스별로 나눠 `fly secrets import --stage`(다음 배포 때 반영). 빈 값은 넣지 않는다
3. user, board는 `--no-public-ips --flycast`로 사설 주소만 받는다. DB 마이그레이션은 서비스가 시작할 때 Flyway가 한다
4. edge는 `scripts/envoy/render.sh`로 Envoy 설정을 만든다. upstream은 `<접두사>-user.flycast`, `<접두사>-board.flycast`이고 CORS는 `CORS_ALLOWED_ORIGINS`다. 그 설정을 이미지에 넣어 배포한다. 공개키는 user가 JWKS로 내놓으므로 edge에는 비밀값이 없다

## 확인

```sh
EDGE=https://matoo-edge.fly.dev scripts/e2e/smoke.sh
fly logs -a matoo-user
```

## 관측

- 로그: stdout JSON(`LogstashEncoder`). `fly logs`로 본다.
- 트레이스: `MANAGEMENT_OTLP_TRACING_ENDPOINT`와 `TRACING_SAMPLE_RATE`를 넣으면 OTLP/HTTP로 직접 보낸다.
- 타협(메모리): Rust 저장소처럼 Grafana Alloy 사이드카를 같은 머신에 두지 않는다. 256MB를 서비스 혼자 쓰게 하고, 서비스가 Grafana Cloud로 직접 보낸다. 실제 Grafana Cloud 전송은 검증하지 않았다.

## 알려진 제약

- Redis Cloud 무료 플랜은 TLS가 없다(타협). 유료 플랜이나 ElastiCache로 옮기면 TLS를 켠다.
- Supabase 연결은 `sslmode=require`(암호화, 인증서 미검증).
- board는 첫 요청에 콜드 스타트 지연이 있다. 네이티브 이미지라 JVM보다 짧다.
- fly 원격 빌더에서의 네이티브 빌드와 실제 배포는 아직 하지 않았다. 원격 빌더 메모리가 모자라면 CI(amd64)에서 이미지를 만들어 `fly deploy --image`로 올린다.
