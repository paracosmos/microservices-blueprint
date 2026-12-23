#!/usr/bin/env sh
# Deploys the three fly apps from the repository root:
#   <prefix>-user  private (Flycast), always on: users, sign-in, the JWKS
#   <prefix>-board private (Flycast), stops when idle
#   <prefix>-edge  public, Envoy: routing, JWT check, CORS
#
# Needs: Docker, .env.prod (.env.prod.sample with deploy/fly/env.sample; the
# same keys as the Rust repository) and a fly account: FLY_API_TOKEN in .env.prod, or else
# `fly auth login`. The script turns the keys into each service's
# environment, with the Rust names (env_user, env_board). Images are built for linux/amd64, pushed to
# fly's registry and deployed as built (`fly deploy --image`), so the image
# that was tested is the one that runs. Flyway migrates each database on
# start.
#
#   scripts/fly/deploy.sh                          # build, set secrets, deploy all
#   scripts/fly/deploy.sh user                     # one app only (user | board | edge)
#   TAG=<tag> SKIP_BUILD=1 scripts/fly/deploy.sh   # deploy images built earlier
#
# The usual path is the GitHub Actions workflow .github/workflows/fly.yml,
# which builds, tests and then runs this script with SKIP_BUILD=1.
#
# Image mode (FLY_IMAGE_MODE, default native) sets the Dockerfile target and
# the machine memory together:
#   native  GraalVM native image, 256 MB machines (starts in about 100 s)
#   jvm     Spring Boot jar on a JRE, 512 MB machines (the JVM dies of OOM in
#           256 MB). Switch here or with the workflow input; nothing else changes.
#
# Telemetry (FLY_TELEMETRY in .env.prod), as in the Rust repository:
#   sidecar (default)  Grafana Alloy runs next to user and board in the same
#                      Machine (fly multi-container Machines, experimental);
#                      the service sends OTLP to 127.0.0.1:4318
#   direct             the service sends OTLP to Grafana Cloud itself
# Both need OTLP_ENDPOINT; without it there is no Alloy and no OTLP.
set -eu

root=$(cd "$(dirname "$0")/../.." && pwd)
cd "$root"
[ -f .env.prod ] || { echo ".env.prod not found: cat .env.prod.sample deploy/fly/env.sample > .env.prod, and fill it in. An env file from before the rename: docs/runbook.md" >&2; exit 1; }

prefix=${FLY_APP_PREFIX:-$(grep -E '^FLY_APP_PREFIX=' .env.prod | cut -d= -f2-)}
prefix=${prefix:-matoo}
mode=${FLY_IMAGE_MODE:-$(grep -E '^FLY_IMAGE_MODE=' .env.prod | cut -d= -f2-)}
mode=${mode:-native}
case "$mode" in
  # board stops when idle; the request that wakes it waits for its start.
  native) vm_memory=256 board_timeout=150s ;;
  jvm) vm_memory=512 board_timeout=60s ;;
  *) echo "FLY_IMAGE_MODE must be native or jvm" >&2; exit 1 ;;
esac
org=$(grep -E '^FLY_ORG=' .env.prod | cut -d= -f2-)
org=${org:-personal}
# Deploy with this repository's own fly account when .env.prod has a token
# (`fly tokens create org`); otherwise the account `fly auth login` chose.
# The token has a space ("FlyV1 ..."); quotes around it are allowed, so the
# Rust repository's script can source the same file.
token=$(grep -E '^FLY_API_TOKEN=' .env.prod | cut -d= -f2- | sed 's/^"\(.*\)"$/\1/' || true)
if [ -n "$token" ]; then export FLY_API_TOKEN="$token"; fi
envfile=.env.prod
only=${1:-all}
tag=${TAG:-$(git rev-parse --short HEAD)-$mode}
registry=registry.fly.io
ALLOY_VERSION=v1.23.0

ensure_app() {
  fly status -a "$1" >/dev/null 2>&1 || fly apps create "$1" --org "$org"
}

. "$root/scripts/lib/spring-env.sh"
check_env_file "$envfile" fly
provider=$(events_provider)

telemetry=${FLY_TELEMETRY:-$(val FLY_TELEMETRY)}
telemetry=${telemetry:-sidecar}
[ -n "$(val OTLP_ENDPOINT)" ] || telemetry=none
case $telemetry in sidecar | direct | none) ;; *)
  echo "FLY_TELEMETRY must be sidecar or direct" >&2; exit 1 ;;
esac
# Alloy does not fit next to a native image in 256 MB: board had not started
# after 5 minutes (2026-12-10). Native machines send telemetry directly.
if [ "$mode" = native ] && [ "$telemetry" = sidecar ]; then
  echo "FLY_IMAGE_MODE=native: telemetry direct (no Alloy sidecar in 256 MB)" >&2
  telemetry=direct
fi

secrets_file=$(mktemp)
build=
trap 'rm -f "$secrets_file"; [ -z "$build" ] || rm -rf "$build"' EXIT

# KEY=VALUE lines on stdin, empty values dropped, staged as secrets of app $1:
# they apply on the next deploy instead of restarting machines now.
# The names staged last are kept in $secret_names for the sidecar config, so
# call it with a redirect, not at the end of a pipe (a subshell).
stage_secrets() {
  lines=$(grep -v '^[^=]*=$')
  secret_names=$(printf '%s\n' "$lines" | cut -d= -f1 | grep -v '^GRAFANA_' || true)
  printf '%s\n' "$lines" | fly secrets import --stage -a "$1"
}

# JSON list of {env_var, name} for the given secret names.
secret_refs() {
  sep=
  for n in "$@"; do
    printf '%s{"env_var":"%s","name":"%s"}' "$sep" "$n" "$n"
    sep=,
  done
}

# Multi-container Machine config: the service ("app", whose image fly deploy
# fills in) and Alloy. In a multi-container Machine fly secrets reach only
# the containers that list them, so each container names its own.
# Alloy takes about 95 s to accept OTLP after a cold start; telemetry sent
# before that is dropped (stdout logs stay in `fly logs`). No container
# healthcheck: with one, the Machine hung at "configuring containers".
sidecar_config() {
  # shellcheck disable=SC2086 # word splitting of the name list is intended
  cat <<JSON
{
  "containers": [
    {
      "name": "app",
      "image": "$registry/$1:$tag",
      "env": {
        "APP_PROFILE": "fly",
        "APP__TELEMETRY__OTLP__ENDPOINT": "http://127.0.0.1:4318"
      },
      "secrets": [$(secret_refs $secret_names)],
      "depends_on": [{ "name": "alloy", "condition": "started" }]
    },
    {
      "name": "alloy",
      "image": "grafana/alloy:$ALLOY_VERSION",
      "files": [
        { "guest_path": "/etc/alloy/config.alloy",
          "local_path": "$root/deploy/fly/alloy/config.alloy" }
      ],
      "secrets": [$(secret_refs GRAFANA_OTLP_ENDPOINT GRAFANA_OTLP_AUTH)]
    }
  ]
}
JSON
}

# Pushes the image of app $1 and deploys it with fly.toml $2; the rest are
# extra `fly deploy` flags. user and board get the Alloy sidecar when
# telemetry is sidecar.
deploy_image() {
  app=$1 config=$2
  shift 2
  docker push "$registry/$app:$tag"
  tmp=
  case "$app:$telemetry" in
    "$prefix-edge":*) ;;
    *:sidecar)
      tmp=$(mktemp -d)
      sidecar_config "$app" > "$tmp/machine.json"
      # fly.toml cannot take the containers list itself: point its
      # [experimental] section at the generated JSON.
      { cat "$config"
        printf '\n[experimental]\n  machine_config = "%s"\n  container = "app"\n' \
          "$tmp/machine.json"
      } > "$tmp/fly.toml"
      config="$tmp/fly.toml"
      ;;
    *)
      # fly deploy keeps the Alloy container of a machine made in sidecar
      # mode, so such a machine is replaced.
      for id in $(fly machine list -a "$app" --json 2>/dev/null |
        jq -r '.[] | select((.config.containers // []) | length > 0) | .id'); do
        fly machine destroy --force -a "$app" "$id"
      done
      ;;
  esac
  # A native image needs about 100 s to start in 256 MB; wait well past it.
  fly deploy -c "$config" -a "$app" --image "$registry/$app:$tag" --ha=false \
    --wait-timeout 10m "$@"
  [ -z "$tmp" ] || rm -rf "$tmp"
}

fly auth docker >/dev/null

# One build step for user and board, so a full deploy compiles each once.
services=
if [ "$only" = all ] || [ "$only" = user ]; then services="$services user"; fi
if [ "$only" = all ] || [ "$only" = board ]; then services="$services board"; fi
if [ -n "$services" ] && [ "${SKIP_BUILD:-}" != 1 ]; then
  # shellcheck disable=SC2086 # the service list is meant to split
  REGISTRY=$registry IMAGE_PREFIX=$prefix PLATFORM=linux/amd64 IMAGE_MODE=$mode \
    "$root/scripts/ci/build-images.sh" "$tag" $services
fi

if [ "$only" = all ] || [ "$only" = user ]; then
  ensure_app "$prefix-user"
  env_user > "$secrets_file"
  stage_secrets "$prefix-user" < "$secrets_file"
  deploy_image "$prefix-user" deploy/fly/user.toml --no-public-ips --flycast --vm-memory "$vm_memory"
fi

if [ "$only" = all ] || [ "$only" = board ]; then
  ensure_app "$prefix-board"
  env_board > "$secrets_file"
  stage_secrets "$prefix-board" < "$secrets_file"
  deploy_image "$prefix-board" deploy/fly/board.toml --no-public-ips --flycast --vm-memory "$vm_memory"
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
  ENVOY_BOARD_TIMEOUT="$board_timeout" \
  ENVOY_EDGE_CLIENT_SECRET="$(val EDGE_CLIENT_SECRET)" \
    "$root/scripts/envoy/render.sh" > "$build/envoy.yaml"
  docker build --platform linux/amd64 -t "$registry/$app:$tag" "$build"
  deploy_image "$app" deploy/fly/edge.toml
  echo "edge: https://$app.fly.dev"
fi
