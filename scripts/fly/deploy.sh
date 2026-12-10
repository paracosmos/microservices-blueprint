#!/usr/bin/env sh
# Deploys the three fly apps from the repository root:
#   <prefix>-user  private (Flycast), always on: users, sign-in, the JWKS
#   <prefix>-board private (Flycast), stops when idle
#   <prefix>-edge  public, Envoy: routing, JWT check, CORS
#
# Needs: Docker, .env.fly (see .env.fly.sample; the same keys as the Rust
# repository) and a fly account: FLY_API_TOKEN in .env.fly, or else
# `fly auth login`. The script turns the keys into the variables Spring
# reads (env_user, env_board). Images are built for linux/amd64, pushed to
# fly's registry and deployed as built (`fly deploy --image`), so the image
# that was tested is the one that runs. Flyway migrates each database on
# start.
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
# Deploy with this repository's own fly account when .env.fly has a token
# (`fly tokens create org`); otherwise the account `fly auth login` chose.
# The token has a space ("FlyV1 ..."); quotes around it are allowed, so the
# Rust repository's script can source the same file.
token=$(grep -E '^FLY_API_TOKEN=' .env.fly | cut -d= -f2- | sed 's/^"\(.*\)"$/\1/' || true)
if [ -n "$token" ]; then export FLY_API_TOKEN="$token"; fi
only=${1:-all}
tag=${TAG:-$(git rev-parse --short HEAD)}
registry=registry.fly.io

ensure_app() {
  fly status -a "$1" >/dev/null 2>&1 || fly apps create "$1" --org "$org"
}

# Value of key $1 in .env.fly (empty if missing).
val() { grep -E "^$1=" .env.fly | tail -1 | cut -d= -f2-; }

# KEY=VALUE lines on stdin, empty values dropped, staged as secrets of app $1:
# they apply on the next deploy instead of restarting machines now.
stage_secrets() {
  grep -v '^[^=]*=$' | fly secrets import --stage -a "$1"
}

# A postgres://user:password@host:port/db?query URL (USER_DATABASE_URL) as the
# Spring datasource of service $1 (USER_DB | POST_DB) in schema $3. The
# password must have no URL special characters (.env.fly.sample).
db_env() {
  rest=${2#*://}
  cred=${rest%%@*} addr=${rest#*@}
  query=
  case "$addr" in *\?*) query=${addr#*\?} ;; esac
  echo "$1_URL=jdbc:postgresql://${addr%%\?*}?${query:+$query&}currentSchema=$3"
  echo "$1_USERNAME=${cred%%:*}"
  echo "$1_PASSWORD=${cred#*:}"
  echo "$1_SCHEMA=$3"
}

# REDIS_URL (redis://user:password@host:port) as Spring's Redis settings.
redis_env() {
  rest=${1#*://}
  cred=${rest%%@*} addr=${rest#*@}
  echo "REDIS_HOST=${addr%%:*}"
  echo "SPRING_DATA_REDIS_PORT=${addr##*:}"
  echo "REDIS_USERNAME=${cred%%:*}"
  echo "REDIS_PASSWORD=${cred#*:}"
}

# Settings both services share: Flyway vendor folder, Redis, telemetry. The
# telemetry names are the Rust services' (APP__TELEMETRY__*). Only "direct"
# is supported here: the service sends to Grafana Cloud itself, with no
# Alloy sidecar (FLY_TELEMETRY=sidecar falls back to direct).
shared_env() {
  echo "DB=postgres"
  redis_env "$(val REDIS_URL)"
  endpoint=$(val OTLP_ENDPOINT)
  if [ -n "$endpoint" ]; then
    echo "APP__TELEMETRY__OTLP__ENDPOINT=${endpoint%/}"
    echo "APP__TELEMETRY__OTLP__HEADERS__AUTHORIZATION=$(val OTLP_AUTHORIZATION)"
    echo "TRACING_SAMPLE_RATE=${TRACING_SAMPLE_RATE:-1.0}"
  fi
  echo "APP__TELEMETRY__SENTRY__DSN=$(val SENTRY_DSN)"
}

# Copies the keys of .env.fly that match $1 (a grep -E pattern) as they are.
pass() { grep -E "^($1)=" .env.fly || true; }

env_user() {
  shared_env
  db_env USER_DB "$(val USER_DATABASE_URL)" "${prefix}_user"
  # JWT keys are made once in .keys/ and reused, so tokens survive a redeploy.
  "$root/scripts/gen-jwt-keys.sh" "$root/.keys"
  if [ "$(val APP__AUTH__OAUTH__GOOGLE__ENABLED)" = true ]; then
    echo "GOOGLE_CLIENT_ID=$(val APP__AUTH__OAUTH__GOOGLE__CLIENT_ID)"
    echo "GOOGLE_CLIENT_SECRET=$(val APP__AUTH__OAUTH__GOOGLE__CLIENT_SECRET)"
    echo "GOOGLE_OAUTH_REDIRECT=$(val APP__AUTH__OAUTH__GOOGLE__REDIRECT_URI)"
  fi
  pass 'APP__MAIL__ENABLED|GMAIL_[A-Z_]+|SES_FROM|AWS_SES_[A-Z_]+'
  pass 'APP__PUSH__ENABLED|VAPID_[A-Z_]+|RECOVERY_[A-Z_]+|NOTIFICATION_[A-Z_]+'
}

env_board() {
  shared_env
  db_env POST_DB "$(val BOARD_DATABASE_URL)" "${prefix}_board"
  pass 'APP__STORAGE__ENABLED|AWS_S3_[A-Z_]+|SUPABASE_[A-Z_]+'
}

# Pushes the image of app $1 and deploys it with fly.toml $2; the rest are
# extra `fly deploy` flags.
deploy_image() {
  app=$1 config=$2
  shift 2
  docker push "$registry/$app:$tag"
  fly deploy -c "$config" -a "$app" --image "$registry/$app:$tag" --ha=false "$@"
}

if [ "${FLY_TELEMETRY:-$(val FLY_TELEMETRY)}" = sidecar ]; then
  echo "FLY_TELEMETRY=sidecar is not supported here; sending direct" >&2
fi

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
  env_user | stage_secrets "$prefix-user"
  deploy_image "$prefix-user" deploy/fly/user.toml --no-public-ips --flycast
fi

if [ "$only" = all ] || [ "$only" = board ]; then
  ensure_app "$prefix-board"
  env_board | stage_secrets "$prefix-board"
  deploy_image "$prefix-board" deploy/fly/board.toml --no-public-ips --flycast
fi

if [ "$only" = all ] || [ "$only" = edge ]; then
  app="$prefix-edge"
  ensure_app "$app"
  # Envoy reads no environment: the config is rendered here and baked into
  # the image. Upstreams are the Flycast addresses (Fly Proxy wakes board).
  build=$(mktemp -d)
  cp deploy/envoy/Dockerfile "$build/"
  cors=$(val CORS_ALLOWED_ORIGINS)
  ENVOY_USER_HOST="$prefix-user.flycast" ENVOY_USER_PORT=80 \
  ENVOY_BOARD_HOST="$prefix-board.flycast" ENVOY_BOARD_PORT=80 \
  ENVOY_XFF_TRUSTED_HOPS=1 ENVOY_CORS_ORIGINS="$cors" \
    "$root/scripts/envoy/render.sh" > "$build/envoy.yaml"
  docker build --platform linux/amd64 -t "$registry/$app:$tag" "$build"
  rm -rf "$build"
  deploy_image "$app" deploy/fly/edge.toml
  echo "edge: https://$app.fly.dev"
fi
