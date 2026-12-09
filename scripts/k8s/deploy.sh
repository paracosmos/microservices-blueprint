#!/usr/bin/env sh
# Builds the native images, pushes them to the minikube registry addon,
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
[ -f .env.k8s ] || { echo ".env.k8s not found; copy .env.k8s.sample" >&2; exit 1; }

tag=${1:-$(git rev-parse --short HEAD)}
registry=${REGISTRY:-localhost:5000}
ns=${NAMESPACE:-matoo}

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

# KEY=VALUE lines of .env.k8s whose key matches $1 (a grep -E pattern),
# empty values dropped, into Secret $2.
apply_secret() {
  file=$(mktemp)
  grep -E "^($1)=" .env.k8s | grep -v '^[^=]*=$' > "$file" || true
  kubectl -n "$ns" create secret generic "$2" --from-env-file="$file" \
    --dry-run=client -o yaml | kubectl apply -f -
  rm -f "$file"
}

shared='DB|REDIS_[A-Z_]+|SPRING_DATA_REDIS_PORT|MANAGEMENT_OTLP_[A-Z_]+|TRACING_SAMPLE_RATE'
apply_secret "$shared|USER_DB_[A-Z]+|JWT_[A-Z_]+|GOOGLE_[A-Z_]+|GMAIL_[A-Z_]+|SES_FROM|AWS_SES_[A-Z_]+|VAPID_[A-Z_]+|RECOVERY_[A-Z_]+|NOTIFICATION_[A-Z_]+" user-secrets
apply_secret "$shared|POST_DB_[A-Z]+|AWS_S3_[A-Z_]+|SUPABASE_[A-Z_]+" board-secrets

# --- release ---------------------------------------------------------------
# Port of a JDBC URL like jdbc:postgresql://host:port/db, or $2 when absent.
jdbc_port() {
  hp=${1#*://}; hp=${hp%%/*}
  case $hp in *:*) echo "${hp##*:}" ;; *) echo "$2" ;; esac
}
value() { grep -E "^$1=" .env.k8s | tail -1 | cut -d= -f2-; }

# NetworkPolicy egress: the DB and Redis ports (Redis Cloud uses a
# per-database port), 443 for AWS and OTLP, 587 for SMTP.
egress_ports="443,587,$(jdbc_port "$(value USER_DB_URL)" 5432),$(jdbc_port "$(value POST_DB_URL)" 5432),$(value SPRING_DATA_REDIS_PORT | grep . || echo 6379)"

helm upgrade --install matoo deploy/helm/matoo -n "$ns" \
  --set image.registry="$registry" --set-string image.tag="$tag" \
  --set "networkPolicy.externalEgressPorts={$egress_ports}" \
  --wait --timeout 5m

echo "Run 'minikube tunnel', map 127.0.0.1 to matoo.local in /etc/hosts, then: EDGE=http://matoo.local scripts/e2e/smoke.sh"
