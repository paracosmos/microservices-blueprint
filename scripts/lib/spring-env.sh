# shellcheck shell=sh
# Turns the deploy env file (.env.prod or .env.k8s; the same keys as the Rust
# repository) into each service's environment, one KEY=VALUE line each: the
# Rust services' names (APP__*), plus the keys of features only this
# repository has (mail, web push, file storage, post search).
# Sourced by scripts/fly/deploy.sh and scripts/k8s/deploy.sh, which set
# envfile, prefix (schema names <prefix>_user, <prefix>_board) and root.
# Which service gets which key unchanged is in .env.prod.sample.
. "${root:-.}/scripts/lib/env-list.sh"

# Value of key $1 in $envfile (empty if missing), with one pair of
# surrounding quotes removed as a shell `. .env` would (KEY="v" or KEY='v').
val() { grep -E "^$1=" "$envfile" | tail -1 | cut -d= -f2- | unquote; }

# Strips one pair of matching surrounding quotes from each line's value.
unquote() { sed -e "s/^\"\(.*\)\"\$/\1/" -e "s/^'\(.*\)'\$/\1/"; }

# A postgres:// URL with currentSchema=$2 added, so each service keeps its
# tables in its own schema (<prefix>_user, <prefix>_board).
with_schema() {
  case "$1" in
    *\?*) echo "$1&currentSchema=$2" ;;
    *) echo "$1?currentSchema=$2" ;;
  esac
}

# Log sinks, as in the Rust deploy: stdout always, otlp when Grafana Cloud is
# set, opensearch when OpenSearch is set.
log_sinks() {
  sinks=stdout
  [ -n "$(val OTLP_ENDPOINT)" ] && sinks="$sinks,otlp"
  [ -n "$(val OPENSEARCH_URL)" ] && sinks="$sinks,opensearch"
  echo "$sinks"
}

# The event broker: rabbitmq (default, AMQP_URL) or redis (Redis Streams on
# REDIS_URL). Fails when the broker's URL is missing.
events_provider() {
  p=$(val EVENTS_PROVIDER)
  p=${p:-rabbitmq}
  case $p in
    rabbitmq) [ -n "$(val AMQP_URL)" ] || { echo "AMQP_URL is required with EVENTS_PROVIDER=rabbitmq" >&2; return 1; } ;;
    redis) ;;
    *) echo "EVENTS_PROVIDER must be rabbitmq or redis" >&2; return 1 ;;
  esac
  echo "$p"
}

# Settings both services share: the broker, Redis and telemetry. $telemetry is direct
# (the service sends OTLP to Grafana Cloud), sidecar (fly only: Alloy in the
# same Machine forwards it, and only Alloy holds the GRAFANA_* credentials)
# or none.
shared_env() {
  echo "APP__EVENTS__PROVIDER=$provider"
  echo "APP__EVENTS__AMQP__URL=$(val AMQP_URL)"
  # Sessions, sign-in counts, recovery codes and revoked members stay in Redis with either broker.
  echo "APP__EVENTS__REDIS__URL=$(val REDIS_URL)"
  echo "APP__TELEMETRY__LOG__SINK=$(log_sinks)"
  opensearch=$(val OPENSEARCH_URL)
  if [ -n "$opensearch" ]; then
    echo "APP__TELEMETRY__LOG__OPENSEARCH__URL=$opensearch"
    echo "APP__TELEMETRY__LOG__OPENSEARCH__RETENTION_DAYS=3"
  fi
  endpoint=$(val OTLP_ENDPOINT)
  case ${telemetry:-direct} in
    direct)
      if [ -n "$endpoint" ]; then
        echo "APP__TELEMETRY__OTLP__ENDPOINT=${endpoint%/}"
        echo "APP__TELEMETRY__OTLP__HEADERS__AUTHORIZATION=$(val OTLP_AUTHORIZATION)"
      fi
      ;;
    sidecar)
      echo "GRAFANA_OTLP_ENDPOINT=${endpoint%/}"
      echo "GRAFANA_OTLP_AUTH=$(val OTLP_AUTHORIZATION)"
      ;;
  esac
  echo "APP__TELEMETRY__SENTRY__DSN=$(val SENTRY_DSN)"
}

# KEY=VALUE lines of the keys of service $1, from $envfile, values unquoted.
pass() {
  for key in $(env_keys_for "$1"); do
    printf '%s=%s\n' "$key" "$(val "$key")"
  done
}

env_user() {
  shared_env
  echo "APP__DATABASE__URL=$(with_schema "$(val USER_DATABASE_URL)" "${prefix}_user")"
  # The JWT key comes from the env file when it has one (the fly workflow,
  # where .keys/ does not persist), else is made once in .keys/ and reused,
  # so tokens survive a redeploy. printf, not echo: some sh builtins expand
  # the literal \n.
  APP__AUTH__JWT__PRIVATE_KEY_PEM=$(val APP__AUTH__JWT__PRIVATE_KEY_PEM)
  [ -n "$APP__AUTH__JWT__PRIVATE_KEY_PEM" ] || eval "$("$root/scripts/gen-jwt-keys.sh" "$root/.keys")"
  printf '%s\n' "APP__AUTH__JWT__PRIVATE_KEY_PEM=$APP__AUTH__JWT__PRIVATE_KEY_PEM"
  pass user
}

env_board() {
  shared_env
  echo "APP__DATABASE__URL=$(with_schema "$(val BOARD_DATABASE_URL)" "${prefix}_board")"
  pass board
}
