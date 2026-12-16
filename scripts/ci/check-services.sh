#!/usr/bin/env sh
# Checks that every service the Helm chart declares exists in the files that
# the chart does not generate (docs/runbook.md, "Adding a service"), and prints
# each missing part. Needs helm.
#
#   scripts/ci/check-services.sh
set -eu

root=$(cd "$(dirname "$0")/../.." && pwd)
cd "$root"
list=$(mktemp)
trap 'rm -f "$list"' EXIT
missing=0

names=$(scripts/services.sh)
rendered=$(helm template list scripts/ci/service-routes -f "$(ls deploy/helm/*/values.yaml)")
printf '%s\n' "$rendered" | sed -n 's/^ *service //p' > "$list"
if [ "$(cut -d' ' -f1 "$list" | sort)" != "$(printf '%s\n' "$names" | sort)" ]; then
  echo "FAIL scripts/services.sh reads other services than helm"; exit 1
fi

need() { # file what pattern
  grep -qE -- "$3" "$1" 2> /dev/null || { echo "MISSING $1: $2"; missing=$((missing + 1)); }
}

while read -r name port; do
  upper=$(printf %s "$name" | tr 'a-z-' 'A-Z_')
  need settings.gradle.kts "module :$name" "^include\\(\":$name\"\\)"
  ls "$name/src/main/resources/db/migration/$name/postgres/"*.sql > /dev/null 2>&1 ||
    { echo "MISSING $name/src/main/resources/db/migration/$name/postgres: the schema"; missing=$((missing + 1)); }
  need deploy/compose/dev.yml "service $name" "^  $name:\$"
  need deploy/compose/initdb/01-init-databases.sql "role $name" "^CREATE ROLE \"?$name\"? "
  need deploy/compose/initdb/01-init-databases.sql "database $name" "^CREATE DATABASE \"?$name\"? "
  need deploy/envoy/envoy.yaml.tmpl "cluster $name" "^    - name: $name\$"
  need scripts/envoy/render.sh "default port $port of $name" "ENVOY_${upper}_PORT:-$port\\}"
  need scripts/envoy/render.sh "default host of $name" "ENVOY_${upper}_HOST:-"
  need "deploy/fly/$name.toml" "the fly app" .
  need .github/workflows/fly.yml "$name in the build matrix" "^ +service: \\[(.*, *)?$name(,.*)?\\]"
  need scripts/lib/spring-env.sh "function env_$(printf %s "$name" | tr - _)" "^env_$(printf %s "$name" | tr - _)\\(\\) "
done < "$list"

[ "$missing" -eq 0 ] || { echo "$missing missing"; exit 1; }
echo "all passed"
