#!/usr/bin/env sh
# End-to-end smoke test through the edge proxy. Needs the stack running
# (deploy/compose/dev.yml plus user and board) and curl and jq on the host.
#
#   scripts/e2e/smoke.sh                     # Envoy on http://localhost:8080
#   EDGE=https://matoo-edge.fly.dev scripts/e2e/smoke.sh
#   EDGE=http://matoo.local EDGE_HEALTH=0 scripts/e2e/smoke.sh   # Envoy Gateway (k8s):
#                                            no /health route at the edge
#
# Creates one member, one post and one comment on each run.
set -eu

edge=${EDGE:-http://localhost:8080}
email="smoke-$(date +%s)-$$@example.com"
password='smoke-pass-1!'
fails=0

check() { # name expected actual
  if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1: expected $2, got $3"; fails=$((fails + 1)); fi
}
status() { curl -s -o /dev/null -w '%{http_code}' "$@"; }

[ "${EDGE_HEALTH:-1}" = 0 ] || check "edge health" 200 "$(status "$edge/health/ready")"
check "JWKS has one RSA key" RSA "$(curl -s "$edge/.well-known/jwks.json" | jq -r '.keys[0].kty')"
check "internal path hidden" 404 "$(status -X POST "$edge/api/v1/user/internal/email/send")"
check "unknown path" 404 "$(status "$edge/nope")"
check "members-only path without token" 401 \
  "$(status -X POST "$edge/api/v1/board/posts" -H 'content-type: application/json' -d '{"title":"t","content":"c"}')"
check "public board list without token" 200 "$(status "$edge/api/v1/board/public")"

signup=$(jq -cn --arg e "$email" --arg p "$password" '{email: $e, password: $p, name: "smoke"}')
login=$(jq -cn --arg e "$email" --arg p "$password" '{email: $e, password: $p}')
check "sign up" 201 "$(status -X POST "$edge/api/v1/user/signup/local" -H 'content-type: application/json' -d "$signup")"

tokens=$(curl -s -X POST "$edge/api/v1/auth/login" -H 'content-type: application/json' -d "$login")
access=$(printf '%s' "$tokens" | jq -r '.accessToken')
refresh=$(printf '%s' "$tokens" | jq -r '.refreshToken')
check "login returns a token" yes "$([ -n "$access" ] && [ "$access" != null ] && echo yes || echo no)"
# base64url without padding: add the "=" that base64 -d needs.
payload=$(printf '%s' "$access" | cut -d. -f2 | tr '_-' '/+')
while [ $(( ${#payload} % 4 )) -ne 0 ]; do payload="$payload="; done
sub=$(printf '%s' "$payload" | base64 -d 2>/dev/null | jq -r '.sub' 2>/dev/null || true)

post=$(curl -s -X POST "$edge/api/v1/board/posts" -H "authorization: Bearer $access" \
  -H 'x-user-id: forged-user' -H 'content-type: application/json' -d '{"title":"smoke","content":"hello"}')
check "token subject present" yes "$([ -n "$sub" ] && [ "$sub" != null ] && echo yes || echo no)"
check "post written as the token's member, forged x-user-id dropped" "$sub" "$(printf '%s' "$post" | jq -r '.userId')"

post_id=$(printf '%s' "$post" | jq -r '.postId')
check "comment on the post" 200 \
  "$(status -X POST "$edge/api/v1/board/posts/$post_id/comments" -H "authorization: Bearer $access" -H 'content-type: application/json' -d '{"content":"nice"}')"
check "public post shows the comment" 1 \
  "$(curl -s "$edge/api/v1/board/public/$post_id" | jq '.comments | length')"

# Same key, audience <aud>-refresh: Envoy answers 403 for a wrong audience.
check "refresh token is not an access token" 403 \
  "$(status -X POST "$edge/api/v1/board/posts" -H "authorization: Bearer $refresh" -H 'content-type: application/json' -d '{"title":"t","content":"c"}')"
check "garbage token" 401 "$(status "$edge/api/v1/user/terms/latest" -H 'authorization: Bearer abc.def.ghi')"

[ "$fails" -eq 0 ] && echo "all passed" || { echo "$fails failed"; exit 1; }
