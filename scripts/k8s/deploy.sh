#!/usr/bin/env sh
# Builds the JVM images, pushes them to the minikube registry addon,
# creates the Secrets, then installs the Helm chart.
#
# Needs: minikube started with a NetworkPolicy-enforcing CNI
# (`minikube start --cni=calico`, addon: registry), Envoy Gateway with the
# GatewayClass `eg` (docs/deploy-k8s.md), kubectl, helm, docker, and the
# registry reachable on localhost:5000 from the Docker daemon (docs/runbook.md).
#
#   scripts/k8s/deploy.sh [tag]     # default tag: current git commit
set -eu

root=$(cd "$(dirname "$0")/../.." && pwd)
cd "$root"
[ -f .env.k8s ] || { echo ".env.k8s not found: cat .env.prod.sample deploy/minikube/env.sample > .env.k8s, and fill it in" >&2; exit 1; }

tag=${1:-$(git rev-parse --short HEAD)}
registry=${REGISTRY:-localhost:5000}
ns=${NAMESPACE:-matoo}

# .env.k8s has the Rust repository's keys; spring-env.sh turns them into each
# service's environment with the Rust services' names, like the fly deploy.
# OTLP goes direct: there is no sidecar here.
telemetry=direct
envfile=.env.k8s
prefix=matoo
. "$root/scripts/lib/spring-env.sh"
check_env_file "$envfile" minikube

kubectl get gatewayclass eg >/dev/null 2>&1 || {
  echo "GatewayClass 'eg' not found: install Envoy Gateway first (docs/deploy-k8s.md)" >&2
  exit 1
}

# --- images ----------------------------------------------------------------
if [ "${SKIP_BUILD:-}" != 1 ]; then
  REGISTRY="$registry" PUSH=1 "$root/scripts/ci/build-images.sh" "$tag"
fi

# --- namespace and secrets -------------------------------------------------
kubectl create namespace "$ns" --dry-run=client -o yaml | kubectl apply -f -
# Pod Security Admission: reject pods that break the "restricted" profile.
kubectl label namespace "$ns" --overwrite \
  pod-security.kubernetes.io/enforce=restricted \
  pod-security.kubernetes.io/enforce-version=latest \
  pod-security.kubernetes.io/warn=restricted \
  pod-security.kubernetes.io/audit=restricted

# KEY=VALUE lines on stdin, empty values dropped, into Secret $1.
apply_secret() {
  file=$(mktemp)
  grep -v '^[^=]*=$' > "$file" || true
  kubectl -n "$ns" create secret generic "$1" --from-env-file="$file" \
    --dry-run=client -o yaml | kubectl apply -f -
  rm -f "$file"
}

provider=$(events_provider)
env_user | apply_secret user-secrets
env_board | apply_secret board-secrets

# --- release ---------------------------------------------------------------
# Port of a URL like postgres://user:pass@host:port/db, or $2 when absent.
url_port() {
  hp=${1#*://}; hp=${hp#*@}; hp=${hp%%/*}; hp=${hp%%\?*}
  case $hp in *:*) echo "${hp##*:}" ;; *) echo "$2" ;; esac
}

# NetworkPolicy egress: the DB, Redis and AMQP ports (Redis Cloud uses a
# per-database port; amqps defaults to 5671), the search engine's port, 443
# for AWS, OTLP and Sentry, 587 for SMTP.
egress_ports="443,587,$(url_port "$(val USER_DATABASE_URL)" 5432),$(url_port "$(val BOARD_DATABASE_URL)" 5432),$(url_port "$(val REDIS_URL)" 6379)"
case $(val AMQP_URL) in
  amqps://*) egress_ports="$egress_ports,$(url_port "$(val AMQP_URL)" 5671)" ;;
  amqp://*) egress_ports="$egress_ports,$(url_port "$(val AMQP_URL)" 5672)" ;;
esac
# A hosted search engine listens on its own port (Aiven: per service).
case $(val APP__SEARCH__URL) in
  https://*) egress_ports="$egress_ports,$(url_port "$(val APP__SEARCH__URL)" 443)" ;;
  http://*) egress_ports="$egress_ports,$(url_port "$(val APP__SEARCH__URL)" 80)" ;;
esac

# The edge secret goes in on stdin, so it stays out of the process list.
printf 'gateway: { trustedClient: { secret: "%s" } }\n' "$(val EDGE_CLIENT_SECRET)" |
  helm upgrade --install matoo deploy/helm/matoo -n "$ns" \
    --set image.registry="$registry" --set-string image.tag="$tag" \
    --set "networkPolicy.externalEgressPorts={$egress_ports}" \
    -f - \
    --wait --timeout 5m

echo "Run 'minikube tunnel', map 127.0.0.1 to matoo.local in /etc/hosts, then: EDGE=http://matoo.local scripts/e2e/smoke.sh"
