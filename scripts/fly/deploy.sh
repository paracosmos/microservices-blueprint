#!/usr/bin/env sh
# Deploys the three fly apps from the repository root:
#   <prefix>-user  private (Flycast), always on: users, sign-in, the JWKS
#   <prefix>-board private (Flycast), stops when idle
#   <prefix>-edge  public, Envoy: routing, JWT check, CORS
#
# Needs: flyctl logged in (`fly auth login`), Docker, and .env.fly (see
# .env.fly.sample). Images are built here for linux/amd64, pushed to fly's
# registry and deployed as built (`fly deploy --image`), so the image that
# was tested is the one that runs. Flyway migrates each database on start.
#
#   scripts/fly/deploy.sh                          # build, set secrets, deploy all
#   scripts/fly/deploy.sh user                     # one app only (user | board | edge)
#   TAG=<tag> SKIP_BUILD=1 scripts/fly/deploy.sh   # deploy images built earlier
#
# To test the images before deploying, build them first (docs/deploy-fly.md):
#   REGISTRY=registry.fly.io PLATFORM=linux/amd64 scripts/ci/build-images.sh <tag>
set -eu

root=$(cd "$(dirname "$0")/../.." && pwd)
cd "$root"
[ -f .env.fly ] || { echo ".env.fly not found; copy .env.fly.sample" >&2; exit 1; }

prefix=$(grep -E '^FLY_APP_PREFIX=' .env.fly | cut -d= -f2-)
prefix=${prefix:-matoo}
org=$(grep -E '^FLY_ORG=' .env.fly | cut -d= -f2-)
org=${org:-personal}
only=${1:-all}
tag=${TAG:-$(git rev-parse --short HEAD)}
registry=registry.fly.io

ensure_app() {
  fly status -a "$1" >/dev/null 2>&1 || fly apps create "$1" --org "$org"
}

# KEY=VALUE lines of .env.fly whose key matches $1 (a grep -E pattern),
# empty values dropped, staged as secrets of app $2: they apply on the next
# deploy instead of restarting machines now.
stage_secrets() {
  grep -E "^($1)=" .env.fly | grep -v '^[^=]*=$' | fly secrets import --stage -a "$2"
}

# Pushes the image of app $1 and deploys it with fly.toml $2; the rest are
# extra `fly deploy` flags.
deploy_image() {
  app=$1 config=$2
  shift 2
  docker push "$registry/$app:$tag"
  fly deploy -c "$config" -a "$app" --image "$registry/$app:$tag" --ha=false "$@"
}

shared='DB|REDIS_[A-Z_]+|SPRING_DATA_REDIS_PORT|MANAGEMENT_OTLP_[A-Z_]+|TRACING_SAMPLE_RATE'

fly auth docker >/dev/null

# One build step for user and board, so a full deploy compiles each once.
services=
if [ "$only" = all ] || [ "$only" = user ]; then services="$services user"; fi
if [ "$only" = all ] || [ "$only" = board ]; then services="$services board"; fi
if [ -n "$services" ] && [ "${SKIP_BUILD:-}" != 1 ]; then
  # shellcheck disable=SC2086 # the service list is meant to split
  REGISTRY=$registry IMAGE_PREFIX=$prefix PLATFORM=linux/amd64 \
    "$root/scripts/ci/build-images.sh" "$tag" $services
fi

if [ "$only" = all ] || [ "$only" = user ]; then
  ensure_app "$prefix-user"
  stage_secrets "$shared|USER_DB_[A-Z]+|JWT_[A-Z_]+|GOOGLE_[A-Z_]+|GMAIL_[A-Z_]+|SES_FROM|AWS_SES_[A-Z_]+|VAPID_[A-Z_]+|RECOVERY_[A-Z_]+|NOTIFICATION_[A-Z_]+" "$prefix-user"
  deploy_image "$prefix-user" deploy/fly/user.toml --no-public-ips --flycast
fi

if [ "$only" = all ] || [ "$only" = board ]; then
  ensure_app "$prefix-board"
  stage_secrets "$shared|POST_DB_[A-Z]+|AWS_S3_[A-Z_]+|SUPABASE_[A-Z_]+" "$prefix-board"
  deploy_image "$prefix-board" deploy/fly/board.toml --no-public-ips --flycast
fi

if [ "$only" = all ] || [ "$only" = edge ]; then
  app="$prefix-edge"
  ensure_app "$app"
  # Envoy reads no environment: the config is rendered here and baked into
  # the image. Upstreams are the Flycast addresses (Fly Proxy wakes board).
  build=$(mktemp -d)
  cp deploy/envoy/Dockerfile "$build/"
  cors=$(grep -E '^CORS_ALLOWED_ORIGINS=' .env.fly | cut -d= -f2-)
  ENVOY_USER_HOST="$prefix-user.flycast" ENVOY_USER_PORT=80 \
  ENVOY_BOARD_HOST="$prefix-board.flycast" ENVOY_BOARD_PORT=80 \
  ENVOY_XFF_TRUSTED_HOPS=1 ENVOY_CORS_ORIGINS="$cors" \
    "$root/scripts/envoy/render.sh" > "$build/envoy.yaml"
  docker build --platform linux/amd64 -t "$registry/$app:$tag" "$build"
  rm -rf "$build"
  deploy_image "$app" deploy/fly/edge.toml
  echo "edge: https://$app.fly.dev"
fi
