#!/usr/bin/env sh
# Loads the images a run of .github/workflows/fly.yml built (with deploy off,
# for example) into the local Docker under fly's registry names, ready for
#   TAG=<tag> SKIP_BUILD=1 scripts/fly/deploy.sh
#
#   scripts/fly/load-images.sh <run-id>    # gh run list -w fly
set -eu

run=${1:?usage: load-images.sh <run-id>}
root=$(cd "$(dirname "$0")/../.." && pwd)
prefix=$(grep -E '^FLY_APP_PREFIX=' "$root/.env.prod" 2>/dev/null | cut -d= -f2- || true)
prefix=${prefix:-matoo}
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT

gh run download "$run" -D "$dir"
for f in "$dir"/*/image-*.tar.gz; do
  # "Loaded image: ci/matoo-<service>:<tag>"
  image=$(gunzip -c "$f" | docker load | sed -n 's/^Loaded image: //p')
  name=${image#ci/matoo-}
  docker tag "$image" "registry.fly.io/$prefix-$name"
  echo "registry.fly.io/$prefix-$name (TAG=${name#*:})"
done
