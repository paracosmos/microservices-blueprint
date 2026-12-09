# 로컬 Kubernetes(minikube) 배포 런북

Helm 차트 `deploy/helm/matoo` 하나가 user, board와 진입점(Gateway API 리소스)을 배포한다. 서비스 목록은 `values.yaml`의 `services:` 맵이다.

진입점은 Envoy Gateway가 만든 Envoy다. fly와 로컬의 Envoy(`deploy/envoy`)와 같은 일을 한다. 라우팅, JWT 검증 후 `x-user-id` 주입, 클라이언트가 보낸 `x-user-id` 제거, CORS, 내부 경로 404다. Ingress 대신 Gateway API를 쓰는 이유는 [Kubernetes 문서](https://kubernetes.io/docs/concepts/services-networking/gateway/)를 본다.

## 차트 구성

| 템플릿 | 내용 |
|---|---|
| `services.yaml` | 서비스마다 Deployment + Service. 프로브 `/actuator/health/liveness`, `/actuator/health/readiness`. 비루트(65532), 읽기 전용 루트 파일시스템(`/tmp`만 `emptyDir`), capabilities 제거 |
| `gateway.yaml` | Gateway(`matoo.local`:80), HTTPRoute 두 개(`-public`: 토큰 선택, `-members`: 토큰 필수), 각각의 SecurityPolicy(JWT, claim `sub` → `x-user-id`, CORS), ClientTrafficPolicy(`x-user-id` 조기 제거), HTTPRouteFilter(내부 경로 404) |
| `networkpolicy.yaml` | 기본 차단 후 필요한 경로만 허용. 들어오는 쪽은 Envoy Gateway 네임스페이스 → user, board HTTP. 나가는 쪽은 DNS, 서비스끼리, 외부 DB, Redis, 443, 587 포트만 |
| `pdb.yaml` | 복제본 2개 이상인 서비스에 PodDisruptionBudget(`minAvailable: 1`) |
| `hpa.yaml` | `autoscaling.enabled=true`일 때만 HPA(`autoscaling/v2`, CPU 70%). 기본은 꺼짐. metrics-server 필요 |

DB 마이그레이션은 각 서비스가 시작할 때 Flyway로 직접 한다. 별도 Job은 없다. 복제본 두 개가 동시에 떠도 Flyway가 스키마 이력 테이블을 잠그므로 한쪽만 적용한다.

## 보안과 가용성 기본값

Kubernetes 공식 문서의 권장 구성을 기본값으로 둔다([Pod Security Standards](https://kubernetes.io/docs/concepts/security/pod-security-standards/), [NetworkPolicy](https://kubernetes.io/docs/concepts/services-networking/network-policies/), [PodDisruptionBudget](https://kubernetes.io/docs/tasks/run-application/configure-pdb/)).

- **Pod Security Admission `restricted`**: `scripts/k8s/deploy.sh`가 네임스페이스에 `pod-security.kubernetes.io/enforce=restricted` 라벨을 붙인다(Argo CD는 `managedNamespaceMetadata`). 서비스는 비루트(65532), 권한 상승 금지, capabilities 제거, seccomp `RuntimeDefault`, 읽기 전용 루트 파일시스템이다. 로그는 stdout으로만 쓴다(`core/src/main/resources/logback-spring.xml`).
- **NetworkPolicy**: CNI가 집행한다. minikube 기본 CNI는 집행하지 않으므로 `--cni=calico`로 클러스터를 만든다. 외부 포트는 `deploy.sh`가 `.env.k8s`의 JDBC URL과 `SPRING_DATA_REDIS_PORT`에서 뽑는다. Argo CD로 배포할 때는 `deploy/argocd/application.yaml`의 `networkPolicy.externalEgressPorts`에 직접 적는다.
- **복제본 2개 + PDB + topologySpread**: 서비스마다 2개를 띄우고 노드와 존에 고르게 흩는다. minikube 노드는 1개라 `ScheduleAnyway`가 기본이고, 여러 존이 있는 클러스터에서는 `topologySpread.whenUnsatisfiable=DoNotSchedule`로 바꾼다.
- **HPA**: 끄는 것이 기본이다. 켜면 Deployment의 `replicas`는 렌더링되지 않는다.
- **종료**: `server.shutdown: graceful`, 단계별 30초. 진행 중 요청을 마치고 내려간다.

시크릿은 values에 넣지 않는다. 각 서비스는 Secret(`user-secrets`, `board-secrets`)을 `envFrom`으로 읽는다. `deploy.sh`가 `.env.k8s`의 키를 서비스별로 나눠 만든다. AWS로 옮길 때는 External Secrets Operator가 같은 이름의 Secret을 만들면 차트는 그대로 쓴다.

## 사전 준비

```sh
brew install helm            # minikube, kubectl, docker는 이미 있다고 가정
minikube start --cni=calico
minikube addons enable registry
# Envoy Gateway(Gateway API CRD 포함)와 GatewayClass, 클러스터에 한 번
helm install eg oci://docker.io/envoyproxy/gateway-helm --version v1.10.0 -n envoy-gateway-system --create-namespace
kubectl apply -f deploy/k8s/gatewayclass.yaml
cp .env.k8s.sample .env.k8s  # DB, Redis, JWT 키(scripts/gen-jwt-keys.sh) 채우기
```

DB와 Redis는 `docker compose -f deploy/compose/dev.yml up -d`로 호스트에 띄운 것을 `host.minikube.internal`로 쓴다.

## 배포

```sh
scripts/k8s/deploy.sh          # 네이티브 이미지 빌드/푸시 -> Secret -> helm upgrade --install
minikube tunnel                # 별도 터미널, Envoy의 LoadBalancer Service 노출
echo "127.0.0.1 matoo.local" | sudo tee -a /etc/hosts
EDGE=http://matoo.local scripts/e2e/smoke.sh
```

이미지 태그는 현재 커밋 해시다. 네이티브 빌드는 서비스마다 수 분이 걸린다. 이미 올린 이미지를 다시 쓸 때는 `SKIP_BUILD=1`.

## 검증 상태

- `helm lint --strict` 통과, `helm template`으로 19개 오브젝트 렌더링 확인.
- minikube에 실제로 올리는 검증은 아직 하지 않았다. Envoy Gateway 리소스 구성은 같은 표준으로 검증을 마친 Rust 저장소(`microservices-blueprint-rust`)의 차트를 그대로 옮겼다.
