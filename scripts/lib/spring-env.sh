# shellcheck shell=sh
# Turns the deploy env file (.env.fly or .env.k8s; the same keys as the Rust
# repository) into the variables Spring reads, one KEY=VALUE line each.
# Sourced by scripts/fly/deploy.sh and scripts/k8s/deploy.sh, which set
# envfile, prefix (schema names <prefix>_user, <prefix>_board) and root.

# Value of key $1 in $envfile (empty if missing).
val() { grep -E "^$1=" "$envfile" | tail -1 | cut -d= -f2-; }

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
# Alloy sidecar.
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

# Copies the keys of $envfile that match $1 (a grep -E pattern) as they are.
pass() { grep -E "^($1)=" "$envfile" || true; }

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
