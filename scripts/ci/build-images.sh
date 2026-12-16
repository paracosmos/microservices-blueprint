#!/usr/bin/env sh
# Builds one image per service from deploy/docker/Dockerfile.
# Used by scripts/k8s/deploy.sh, scripts/fly/deploy.sh and the Jenkinsfile.
#
#   REGISTRY=localhost:5000 PUSH=1 scripts/ci/build-images.sh <tag> [service...]
#
#   service       a name from scripts/services.sh (default: all of them)
#   REGISTRY      image name prefix (default localhost:5000)
#   IMAGE_PREFIX  image name is <REGISTRY>/<IMAGE_PREFIX>-<service> (default matoo)
#   PLATFORM      target platform, e.g. linux/amd64 for fly.io from Apple
#                 Silicon (emulated, slower); default is the Docker host's
#   IMAGE_MODE    jvm (default) or native: the Dockerfile target. native is
#                 for fly.io only (~10.5 GB of memory to build)
#   NATIVE_IMAGE_XMX  native-image heap (Dockerfile default 8g; 12g on a 16 GB runner)
#   NATIVE_IMAGE_EXTRA  extra native-image flags (e.g. -Os)
#   PUSH=1        push after the build
#
# A native image is a binary for one OS and CPU, so build for the platform
# that runs it, then test and deploy that same image.
set -eu

tag=${1:?usage: build-images.sh <tag> [service...]}
shift
registry=${REGISTRY:-localhost:5000}
prefix=${IMAGE_PREFIX:-matoo}
mode=${IMAGE_MODE:-jvm}
case "$mode" in jvm | native) ;; *) echo "IMAGE_MODE must be jvm or native" >&2; exit 1 ;; esac

root=$(cd "$(dirname "$0")/../.." && pwd)
cd "$root"
known=$(scripts/services.sh)
services=${*:-$known}

for name in $services; do
  printf '%s\n' "$known" | grep -qxF -- "$name" || { echo "unknown service: $name" >&2; exit 1; }
done

for name in $services; do
  image="$registry/$prefix-$name:$tag"
  echo "==> $image $mode ${PLATFORM:-}"
  docker build ${PLATFORM:+--platform "$PLATFORM"} -f deploy/docker/Dockerfile --target "$mode" \
    --build-arg SERVICE="$name" ${NATIVE_IMAGE_XMX:+--build-arg NATIVE_IMAGE_XMX="$NATIVE_IMAGE_XMX"} \
    ${NATIVE_IMAGE_EXTRA:+--build-arg NATIVE_IMAGE_EXTRA="$NATIVE_IMAGE_EXTRA"} \
    -t "$image" .
  [ "${PUSH:-0}" != 1 ] || docker push "$image"
done
