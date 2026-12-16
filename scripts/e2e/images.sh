#!/usr/bin/env sh
# Runs two built images (user, board) with PostgreSQL, RabbitMQ, Redis and Envoy from
# deploy/compose/dev.yml, then the smoke test. The fly workflow
# (.github/workflows/fly.yml) uses it to test the images before deploying
# them; it works the same locally.
#
#   scripts/e2e/images.sh <user-image> <board-image> [memory]
#
#   memory   container limit, as on fly: 256m for native (default), 512m for jvm
#
# A throwaway stack (compose project matoo-e2e) with its own JWT key; its
# containers and volumes are removed at the end. It publishes the same ports
# as the dev stack (5432, 6379, 8080, 8082, 8083), so stop that stack first.
# Needs Docker Compose 2.24 or later (env_file with required: false).
set -eu

user=${1:?usage: images.sh <user-image> <board-image> [memory]}
board=${2:?usage: images.sh <user-image> <board-image> [memory]}
memory=${3:-256m}

root=$(cd "$(dirname "$0")/../.." && pwd)
cd "$root"
work=$(mktemp -d)
compose() { docker compose -p matoo-e2e -f deploy/compose/dev.yml --profile app "$@"; }
cleanup() {
  compose down -v >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

keys=$("$root/scripts/gen-jwt-keys.sh" "$work/keys")
printf '%s\n' "$keys" | sed "s/^export //; s/='\(.*\)'$/=\1/" > "$work/env"
export APP_ENV_FILE="$work/env" USER_IMAGE="$user" BOARD_IMAGE="$board" APP_MEMORY="$memory"
export ENVOY_USER_HOST=user ENVOY_BOARD_HOST=board

start=$(date +%s)
compose up -d
# A native image in 256m can take about 100 s to start on a slow host.
for port in 8082 8083; do
  until curl -sf "http://localhost:$port/actuator/health/readiness" >/dev/null; do
    if [ $(($(date +%s) - start)) -ge 300 ]; then
      compose ps -a
      compose logs --tail 80
      exit 1
    fi
    sleep 2
  done
done
# The edge's /health/ready is a fixed answer: it shows the listener is up.
until curl -sf http://localhost:8080/health/ready >/dev/null; do
  [ $(($(date +%s) - start)) -lt 300 ] || { compose ps -a; compose logs --tail 80; exit 1; }
  sleep 2
done
echo "services ready in $(($(date +%s) - start)) s"
docker stats --no-stream --format '{{.Name}} {{.MemUsage}}' matoo-e2e-user-1 matoo-e2e-board-1
# On a failure, the service logs show why (CI keeps nothing else).
# shellcheck disable=SC2046 # one argument a service
"$root/scripts/e2e/smoke.sh" || { compose logs --tail 80 $(scripts/services.sh); exit 1; }
