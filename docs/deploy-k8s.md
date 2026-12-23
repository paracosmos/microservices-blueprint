# Local Kubernetes (minikube) deployment runbook

One Helm chart, `deploy/helm/matoo`, deploys user, board and the entry point (Gateway API resources). The services are the `services:` map in `values.yaml`, and each key is the Kubernetes Service name. A service's entry also declares what the edge sends to it (`routes`): the templates name no service.

The entry point is the Envoy that Envoy Gateway creates. It does the same job as the Envoy on fly and locally (`deploy/envoy`): routing, JWT verification then `x-user-id` injection, removal of a client-sent `x-user-id`, CORS, and 404 for internal paths. For why Gateway API instead of Ingress, see the [Kubernetes docs](https://kubernetes.io/docs/concepts/services-networking/gateway/).

## Chart layout

| Template | Contents |
|---|---|
| `services.yaml` | A Deployment + Service per service. Probes `/actuator/health/liveness`, `/actuator/health/readiness`. Non-root (65532), read-only root filesystem (only `/tmp` as `emptyDir`), capabilities dropped |
| `gateway.yaml` | From `services.<name>.routes`: Gateway (`matoo.local`:80), two HTTPRoutes (`-public`: token optional, `-members`: token required) with one rule per service, an HTTPRoute and a BackendTrafficPolicy per route with `perMinute`, two SecurityPolicies that cover all of them (`-public`, `-members`: JWT, claims `sub` -> `x-user-id` and `role` -> `x-user-role`, CORS), ClientTrafficPolicy (early `x-user-id` and `x-user-role` removal), HTTPRouteFilter (404 for internal paths) |
| `jobs.yaml` | A CronJob `<service>-<job>` per `services.<name>.jobs` entry: the service's image run with the job's name as its command |
| `networkpolicy.yaml` | Deny by default, then allow only the needed paths. Ingress: Envoy Gateway namespace -> user, board HTTP. Egress: DNS, service to service, and external database, Redis, AMQP, 443 and 587 only |
| `pdb.yaml` | A PodDisruptionBudget (`minAvailable: 1`) for services with two or more replicas |
| `hpa.yaml` | An HPA (`autoscaling/v2`, CPU 70%) only when `autoscaling.enabled=true`. Off by default. Needs metrics-server |

Each service runs its own database migration with Flyway at startup. There is no separate Job. When two replicas start at once, Flyway locks the schema history table so only one applies it.

Route settings (`values.yaml` lists them): a route without `public: true` needs a valid token, and a route without `perMinute` has no limit. The chart refuses to render a wrong entry: an unknown key in a route or job, a match declared twice, an internal path or one with a trailing slash, a `perMinute` below 1, not exactly one `jwks: true`, or the former `gateway.publicPaths`, `gateway.rateLimit` and `jobs`. Gateway API allows 16 rules in an HTTPRoute, so the shared `-public` route holds up to 15 services.

Values for small or stalled nodes; the defaults keep the usual behavior: `probes.timeoutSeconds` and `probes.startupFailureThreshold` (every service), `strategy` (Deployment strategy, e.g. `{type: Recreate}` without memory for a second pod), `gateway.envoyProxy` (the whole spec of an EnvoyProxy for this Gateway; it replaces the one of the GatewayClass) and `gateway.xffTrustedCIDRs` (networks whose `X-Forwarded-For` counts, instead of `gateway.xffNumTrustedHops`).

## Security and availability defaults

The defaults follow the configurations the official Kubernetes docs recommend ([Pod Security Standards](https://kubernetes.io/docs/concepts/security/pod-security-standards/), [NetworkPolicy](https://kubernetes.io/docs/concepts/services-networking/network-policies/), [PodDisruptionBudget](https://kubernetes.io/docs/tasks/run-application/configure-pdb/)).

- **Pod Security Admission `restricted`**: `scripts/k8s/deploy.sh` labels the namespace `pod-security.kubernetes.io/enforce=restricted` (Argo CD uses `managedNamespaceMetadata`). Services run non-root (65532), with no privilege escalation, capabilities dropped, seccomp `RuntimeDefault` and a read-only root filesystem. Logs go to stdout only (`core/src/main/resources/logback-spring.xml`).
- **NetworkPolicy**: the CNI enforces it. minikube's default CNI does not, so create the cluster with `--cni=calico`. `deploy.sh` takes the external ports from the database, Redis and AMQP URLs in `.env.k8s`. With Argo CD, write them in `networkPolicy.externalEgressPorts` in `deploy/argocd/application.yaml`.
- **Two replicas + PDB + topologySpread**: each service runs two pods spread across nodes and zones. minikube has one node, so `ScheduleAnyway` is the default; on a multi-zone cluster, switch to `topologySpread.whenUnsatisfiable=DoNotSchedule`.
- **HPA**: off by default. When on, the Deployment's `replicas` is not rendered.
- **Shutdown**: `server.shutdown: graceful`, 30 seconds per phase. In-flight requests finish before the pod goes down.

Secrets do not go into values, with one exception ([trusted client address](#trusted-client-address)). Each service reads its Secret (`user-secrets`, `board-secrets`) through `envFrom`. `deploy.sh` turns the keys in `.env.k8s` (the same keys as the Rust repository and `.env.prod`) into each service's environment with the Rust services' names, per service (`scripts/lib/spring-env.sh`). On AWS, if External Secrets Operator creates Secrets with the same names, the chart works unchanged.

## SLO alerts

The availability SLO is the same as the Rust repository's: 99.5% of API responses are not 5xx over 30 days, alerted on the error budget's burn rate with two windows each ([Google SRE workbook, Alerting on SLOs](https://sre.google/workbook/alerting-on-slos/)):

| Alert | Burn rate | Windows | Ratio of 5xx responses |
| --- | --- | --- | --- |
| `MatooAvailabilityBudgetBurnFast` (page) | 14.4 | 1 h and 5 min | > 7.2% |
| `MatooAvailabilityBudgetBurnSlow` (ticket) | 6 | 6 h and 30 min | > 3% |

With the Prometheus Operator in the cluster, `monitoring.prometheusRule.enabled: true` adds them as a `PrometheusRule` on `http_server_requests_seconds_count` (per scrape `job`, `/api/` routes only). Set `monitoring.prometheusRule.labels` to what the Prometheus `ruleSelector` expects. The chart does not make the cluster scrape `/actuator/prometheus`: add a `ServiceMonitor` or a scrape job, and an ingress rule for the scraper while NetworkPolicy is on. Without the operator's CRDs, enabling it makes the install fail. There is no latency alert: the services publish no histogram buckets, so the share of requests within 500 ms cannot be computed. `scripts/ci/check-slo-rules.sh` checks the rendered rules with promtool and runs their unit tests.

## Trusted client address

`gateway.trustedClient.secret` lets a front end name the user each rate limit counts (what it does, how to check and rotate it: [runbook](runbook.md)). `scripts/k8s/deploy.sh` takes it from `EDGE_CLIENT_SECRET` in `.env.k8s`.

- Any other `helm upgrade`: keep the value in a values file outside Git that only the deploying user can read, and pass that file with `-f` on every upgrade. A value set once with `--set-string` is gone after the next upgrade without it, and the limits are then shared again without an error.
- Argo CD: add the parameter to the Application in the cluster, not to `deploy/argocd/application.yaml` in Git. Applying that file again drops the parameter, so add it again afterwards. Editing the BackendTrafficPolicy by hand does not last: `selfHeal` puts it back.
- COMPROMISE: Envoy Gateway matches headers against literal values and cannot read a Secret, so the value is plain text in the BackendTrafficPolicies and in the Helm release. Limit who may read those in the namespace.

## Prerequisites

```sh
brew install helm            # assumes minikube, kubectl and docker are installed
minikube start --cni=calico
minikube addons enable registry
# Envoy Gateway (with the Gateway API CRDs) and the GatewayClass, once per cluster
helm install eg oci://docker.io/envoyproxy/gateway-helm --version v1.10.1 -n envoy-gateway-system --create-namespace
kubectl apply -f deploy/k8s/gatewayclass.yaml
cat .env.prod.sample deploy/minikube/env.sample > .env.k8s  # the shared settings with the compose URLs; the JWT key is made in .keys/
```

Use the database, RabbitMQ and Redis started on the host with `docker compose -f deploy/compose/dev.yml up -d`, through `host.minikube.internal`. With CloudAMQP (LavinMQ) as the broker, also set `APP__EVENTS__AMQP__QUEUE_TYPE=classic`.

## Deploy

```sh
scripts/k8s/deploy.sh          # build/push JVM images -> Secrets -> helm upgrade --install
minikube tunnel                # separate terminal; exposes Envoy's LoadBalancer Service
echo "127.0.0.1 matoo.local" | sudo tee -a /etc/hosts
EDGE=http://matoo.local scripts/e2e/smoke.sh
```

The image tag is the current commit hash. The images are JVM images (native images are for fly.io only); each pod has a 512Mi limit. To reuse images already pushed, set `SKIP_BUILD=1`.

## Verification status

- `helm lint --strict` passes, and `helm template` renders 19 objects.
- Deployed to minikube (docker driver, calico CNI) on 2026-12-10, with arm64 native images and again with JVM images:
  - `scripts/e2e/smoke.sh` passed every check through Envoy Gateway, with `EDGE_HEALTH=0` because the Gateway routes only the API paths.
  - The namespace enforces the `restricted` Pod Security level, and a pod in the namespace could not call `user` directly (NetworkPolicy).
- Without `sudo` there is no `minikube tunnel` or `/etc/hosts` entry. In that case, reach the Gateway with `kubectl port-forward` on its Envoy service and point curl at it with a `connect-to` line in a `.curlrc` under `CURL_HOME`. The Gateway then stays `Programmed=False` (no address), so Argo CD reports the app as `Progressing` although every workload is healthy.
