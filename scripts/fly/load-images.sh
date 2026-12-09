#!/usr/bin/env sh
# Loads the native images that .github/workflows/native-images.yml built into
# the local Docker, ready for `TAG=<tag> SKIP_BUILD=1 scripts/fly/deploy.sh`.
#
#   scripts/fly/load-images.sh <run-id>    # gh run list -w native-images
set -eu

run=${1:?usage: load-images.sh <run-id>}
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT

gh run download "$run" -D "$dir"
for f in "$dir"/*/image-*.tar.gz; do
  gunzip -c "$f" | docker load
done
