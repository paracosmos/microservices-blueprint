#!/usr/bin/env sh
# Builds one native image per service from deploy/docker/Dockerfile.
# Used by scripts/k8s/deploy.sh and deploy/jenkins/Jenkinsfile.
#
#   REGISTRY=localhost:5000 PUSH=1 scripts/ci/build-images.sh <tag> [service...]
#
# services: user board (default: both). PUSH=1 pushes after the build.
# The edge proxy is Envoy: Kubernetes uses Envoy Gateway's image, fly.io
# builds deploy/envoy.
set -eu

tag=${1:?usage: build-images.sh <tag> [service...]}
shift
registry=${REGISTRY:-localhost:5000}
services=${*:-user board}

root=$(cd "$(dirname "$0")/../.." && pwd)
cd "$root"

for name in $services; do
  case "$name" in
    user | board) ;;
    *) echo "unknown service: $name" >&2; exit 1 ;;
  esac
  image="$registry/matoo-$name:$tag"
  echo "==> $image"
  docker build -f deploy/docker/Dockerfile --build-arg SERVICE="$name" -t "$image" .
  [ "${PUSH:-0}" != 1 ] || docker push "$image"
done
