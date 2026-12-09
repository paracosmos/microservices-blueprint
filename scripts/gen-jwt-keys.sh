#!/usr/bin/env sh
# Prints JWT signing keys as KEY=VALUE lines (base64 DER on one line, the
# format JwtUtil reads): an ES256 (P-256) pair for access tokens and one for
# refresh tokens. Keys are created once in <dir> (default .keys, gitignored)
# and reused on later runs, so tokens survive a redeploy.
#
#   scripts/gen-jwt-keys.sh [dir] >> .env.k8s
set -eu

dir=${1:-.keys}
mkdir -p "$dir"
umask 077

for name in access refresh; do
  [ -f "$dir/$name.pem" ] || openssl genpkey -algorithm EC \
    -pkeyopt ec_paramgen_curve:P-256 -out "$dir/$name.pem"
done

der() { openssl base64 -A; }
upper() { echo "$1" | tr '[:lower:]' '[:upper:]'; }
for name in access refresh; do
  key=$(upper "$name")
  echo "JWT_${key}_PRIVATE_KEY=$(openssl pkcs8 -topk8 -nocrypt -in "$dir/$name.pem" -outform DER | der)"
  echo "JWT_${key}_PUBLIC_KEY=$(openssl pkey -in "$dir/$name.pem" -pubout -outform DER | der)"
done
