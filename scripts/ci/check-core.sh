#!/usr/bin/env sh
# Checks that core names no service, and that services meet only through their
# contracts modules (AGENTS.md, "Dependency conventions").
# Names are found by the forms they take (stream, package, constant): a service
# may be called `user`, which is also a plain word.
#
#   scripts/ci/check-core.sh
set -eu

root=$(cd "$(dirname "$0")/../.." && pwd)
cd "$root"
bad=0

names=$(scripts/services.sh)
any=$(printf '%s' "$names" | tr '\n' '|')
upper=$(printf '%s' "$any" | tr 'a-z-' 'A-Z_')

found=$(grep -rnE -- \
  "\"($any)([\".]|[-_]events)|[./]($any)\"|logs-($any)([^a-z]|\$)|(^|[^a-z-])($any)-(service|contracts)([^a-z]|\$)|com[./]matoo[./]($any)([^a-z]|\$)|(^|[^A-Z_])($upper)_EVENTS" \
  core/src core/build.gradle.kts) && code=0 || code=$?
[ "$code" -le 1 ] || exit "$code"
[ -z "$found" ] || { printf 'FAIL core names a service\n%s\n' "$found"; bad=1; }

# Refuses the project dependencies of a build file that its owner may not have.
# settings.gradle.kts says which folder a module is in; by default its own name.
modules() { # owner build-file
  awk -v owner="$1" -v build="$2" '
    FNR == NR {
      if (match($0, /project\(":[^"]+"\)\.projectDir = file\("[^"]+"\)/)) { split($0, part, "\""); dir[substr(part[2], 2)] = part[4] }
      next
    }
    { text = text " " $0 }
    END {
      if (text ~ /[^a-zA-Z.]projects\.[a-z]/) { print "FAIL " build " uses a projects accessor; write project(\":name\")"; bad = 1 }
      while (match(text, /project\([^)"]*":[^"]+"/)) {
        module = substr(text, RSTART, RLENGTH); text = substr(text, RSTART + RLENGTH)
        sub(/.*":/, "", module); sub(/"$/, "", module)
        folder = module in dir ? dir[module] : module
        ok = module == "core" || (owner != "core" && build !~ /\/contracts\// && (module ~ /-contracts$/ || folder == owner || index(folder, owner "/") == 1))
        if (!ok) { print "FAIL " build " may not depend on :" module; bad = 1 }
      }
      exit bad
    }' settings.gradle.kts "$2" || bad=1
}

modules core core/build.gradle.kts
for name in $names; do
  [ -f "$name/build.gradle.kts" ] || { echo "FAIL no module folder for the service $name"; bad=1; continue; }
  for build in $(find "$name" -name build.gradle.kts -not -path '*/build/*'); do modules "$name" "$build"; done
done

[ "$bad" -eq 0 ] || exit 1
echo "all passed"
