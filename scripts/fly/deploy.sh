#!/usr/bin/env sh
# Deploys the three fly apps from the repository root:
#   <prefix>-user  private (Flycast), always on: users, sign-in, the JWKS
#   <prefix>-board private (Flycast), stops when idle
#   <prefix>-edge  public, Envoy: routing, JWT check, CORS
#
# Needs: flyctl logged in (`fly auth login`) and .env.fly (see .env.fly.sample).
# user and board are GraalVM native images built from deploy/docker/Dockerfile
# on fly's remote builder (linux/amd64), so local Docker is not required.
# Flyway migrates each database when its service starts.
#
#   scripts/fly/deploy.sh            # set secrets, deploy all
#   scripts/fly/deploy.sh user       # one app only (user | board | edge)
set -eu

root=$(cd "$(dirname "$0")/../.." && pwd)
cd "$root"
[ -f .env.fly ] || { echo ".env.fly not found; copy .env.fly.sample" >&2; exit 1; }

prefix=$(grep -E '^FLY_APP_PREFIX=' .env.fly | cut -d= -f2-)
prefix=${prefix:-matoo}
org=$(grep -E '^FLY_ORG=' .env.fly | cut -d= -f2-)
org=${org:-personal}
only=${1:-all}

ensure_app() {
  fly status -a "$1" >/dev/null 2>&1 || fly apps create "$1" --org "$org"
}

# KEY=VALUE lines of .env.fly whose key matches $1 (a grep -E pattern),
# empty values dropped, staged as secrets of app $2: they apply on the next
# deploy instead of restarting machines now.
stage_secrets() {
  grep -E "^($1)=" .env.fly | grep -v '^[^=]*=$' | fly secrets import --stage -a "$2"
}

shared='DB|REDIS_[A-Z_]+|SPRING_DATA_REDIS_PORT|MANAGEMENT_OTLP_[A-Z_]+|TRACING_SAMPLE_RATE'

deploy() {
  fly deploy . -c "deploy/fly/$1.toml" -a "$prefix-$1" \
    --dockerfile deploy/docker/Dockerfile --remote-only --ha=false \
    --no-public-ips --flycast
}

if [ "$only" = all ] || [ "$only" = user ]; then
  ensure_app "$prefix-user"
  stage_secrets "$shared|USER_DB_[A-Z]+|JWT_[A-Z_]+|GOOGLE_[A-Z_]+|GMAIL_[A-Z_]+|SES_FROM|AWS_SES_[A-Z_]+|VAPID_[A-Z_]+|RECOVERY_[A-Z_]+|NOTIFICATION_[A-Z_]+" "$prefix-user"
  deploy user
fi

if [ "$only" = all ] || [ "$only" = board ]; then
  ensure_app "$prefix-board"
  stage_secrets "$shared|POST_DB_[A-Z]+|AWS_S3_[A-Z_]+|SUPABASE_[A-Z_]+" "$prefix-board"
  deploy board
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
  fly deploy "$build" -c "$root/deploy/fly/edge.toml" -a "$app" \
    --dockerfile "$build/Dockerfile" --ha=false
  rm -rf "$build"
  echo "edge: https://$app.fly.dev"
fi
