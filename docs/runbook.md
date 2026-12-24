# Operations runbook

Local run, image builds, Kubernetes, fly.io and CI/CD, in order. Deployment details are in [deploy-k8s.md](deploy-k8s.md) and [deploy-fly.md](deploy-fly.md).

## 1. Tools

| Tool | Used for |
|---|---|
| JDK 21 | Build and run. Gradle fetches the toolchain through foojay |
| Docker | Local database, RabbitMQ, Redis, Envoy, JVM image builds (about 2GB while building; minikube needs 6GB more) |
| minikube, kubectl, Helm | Section 5 |
| flyctl | Section 5 |
| jq, curl | `scripts/e2e/smoke.sh` |

## 2. Build and test

```sh
./gradlew build          # compile, tests, ktlint, detekt, ArchUnit
```

After changing dependencies, rewrite the verification metadata.

```sh
./gradlew --write-verification-metadata sha256 build
```

### 2-1. Profiles and configuration

| Profile | Where | What |
|---|---|---|
| `local` | Your machine | Values exported from `.env`. Human-readable logs, trace sampling 1.0 when `APP__TELEMETRY__OTLP__ENDPOINT` is set, Swagger |
| `k8s` | Kubernetes | JSON logs. Values come from Secrets as environment variables |
| `fly` | fly.io | JSON logs, IPv6 binding (`::`, for Flycast). Values come from fly secrets as environment variables |

Every secret is an environment variable (Twelve-Factor). The keys are listed in `.env.sample` (local) and `.env.prod.sample` (every deploy target); `deploy/<target>/env.sample` adds what one target needs.

## 3. Run locally

```sh
docker compose -f deploy/compose/dev.yml up -d --wait   # PostgreSQL, RabbitMQ, Redis, Envoy (:8080)
set -a; . ./.env; set +a                                # export .env (APP_PROFILE=local and the rest)
eval "$(scripts/gen-jwt-keys.sh)"                       # JWT key, made once in .keys/
APP__DATABASE__URL=postgres://user:user@localhost:5432/user \
  APP__EVENTS__REDIS__URL=redis://localhost:6379 ./gradlew :user:bootRun
APP__DATABASE__URL=postgres://board:board@localhost:5432/board \
  APP__EVENTS__REDIS__URL=redis://localhost:6379 ./gradlew :board:bootRun
EDGE=http://localhost:8080 scripts/e2e/smoke.sh
```

The services read only environment variables, never a `.env` file, with the Rust services' names (`APP_PROFILE`, `APP__DATABASE__URL`, `APP__EVENTS__REDIS__URL`, `APP__AUTH__JWT__PRIVATE_KEY_PEM`), so export `.env` into the shell first, or use direnv. Each service has its own database, so set `APP__DATABASE__URL` per command.

Each service creates its schema with Flyway at startup. Call the services through Envoy. Called directly (8082, 8083), there is no JWT check and anyone can set `x-user-id`.

**API documentation** (local profile only): each service serves its OpenAPI document at `/v3/api-docs` and Swagger UI at `/swagger-ui.html`, on its own port: http://localhost:8082/swagger-ui.html (user) and http://localhost:8083/swagger-ui.html (board). The edge does not route them, and they are off in every other profile (the default in `application.yml`). JVM builds only: a native image is built without springdoc, since Spring AOT leaves it out while it is off.

### 3-1. Sign-in, refresh and limits

The auth API is the same as in the Rust repository, so one front end works with both.

| Call | Body | Answer |
|---|---|---|
| `POST /api/v1/users` | `{email, password, nickname, agreedTermsIds, locale?}` | 201 `{id, email, nickname, locale}`; 409 for a registered email; 400 without every required terms version in effect (3-3) or for an unknown `locale` (3-5d) |
| `POST /api/v1/auth/signin` | `{email, password}` | 200 tokens; the same 401 for an unknown email and a wrong password |
| `POST /api/v1/auth/refresh` | `{refreshToken}` | 200 new tokens; 401 for a spent, revoked or unknown token |
| `POST /api/v1/auth/signout` | `{refreshToken}` | 204 |
| `POST /api/v1/auth/password` (token) | `{currentPassword, newPassword}`, `X-MFA-Code` with TOTP on | 204 and every refresh session ends; 403 wrong current password (type `urn:blueprint:problem:wrong-password`) or a missing or wrong one-time code (`urn:blueprint:problem:mfa-code-required`, `urn:blueprint:problem:mfa-code-wrong`; checked after the current password, 3-1b), 400 new password outside 15 to 128 characters, 409 OAuth-only account, 429 after more than 5 failures in 15 minutes per member, 503 changed but other sessions not ended (sign out elsewhere) |
| `GET` / `DELETE /api/v1/users/me` | | profile / 204 (withdraw, 3-5) |
| `PATCH /api/v1/users/me` (token) | `{nickname?, locale?}`, at least one | 200 changed profile; 400 for an invalid nickname (3-7) or an unknown `locale` (3-5d) |
| `POST /api/v1/users/me/restore` (token) | | 204 within the retention; 404 otherwise (3-5) |

Tokens: `{accessToken, tokenType: "Bearer", expiresIn, refreshToken, refreshExpiresIn}` with `Cache-Control: no-store`. The access token lasts 15 minutes; the refresh token is opaque, lasts 14 days and is replaced on every use. A spent refresh token used again after 10 seconds ends the whole session (RFC 9700 section 4.14.2).

Limits: Envoy allows 20 calls a minute to `/api/v1/auth/*`, as many to each recovery and password reset path (3-5b), and 5 sign-ups a minute, per client address (`ENVOY_AUTH_RATE_PER_MINUTE`, `ENVOY_SIGN_UP_RATE_PER_MINUTE`; Helm `services.user.routes.<name>.perMinute`), then answers 429. user also locks an email for the rest of a 15-minute window after more than 5 sign-in attempts without a success (`APP__AUTH__SIGN_IN__*`). Passwords need 15 to 128 characters (NIST SP 800-63B-4). COMPROMISE: anyone who knows an email can keep it locked with wrong passwords; larger systems add per-device trust or a CAPTCHA.

Behind a front end that calls for its users (the Next.js BFF), the edge sees one address for everyone, so all users would share these limits. `EDGE_CLIENT_SECRET` fixes that: the front end sends it in `x-edge-client-secret` and the user's address in `x-edge-client-ip` (an IPv6 address as its /64), and the edge then counts per user. The edge believes the address only with the right secret; without it, or with a wrong one, a request counts by its connection's address, so a forged address gains nothing. The edge removes both headers before the services. This is the shared-secret header AWS recommends between [CloudFront and a load balancer](https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/restrict-access-to-load-balancer.html).

- Turn on: generate a value (`openssl rand -base64 32 | tr '+/' '-_' | tr -d '='`), set it at the edge first (`.env.prod` or `.env.k8s` and deploy; other clusters: [deploy-k8s.md](deploy-k8s.md#trusted-client-address)), then as `EDGE_CLIENT_SECRET` in the front end. An edge from before this feature would pass the headers on to the services.
- Check: a wrong secret raises no error, the limits just stay shared. Put `x-edge-client-secret: <value>` and `x-edge-client-ip: 192.0.2.1` in a file only you can read and send 21 quick `POST /api/v1/auth/refresh` with `curl -H @<file>` (a secret on the command line ends up in the shell history) straight to one Envoy: the 21st answers 429, and one with `192.0.2.2` does not. Through a load balancer the calls spread over the replicas.
- Rotate: set the new value at the edge, then in the front end. Between the two the limits are shared again; nothing fails.
- COMPROMISE: each Envoy counts on its own, so N replicas allow up to N times the limit. A global limit needs Envoy's rate limit service with Redis; the email lock in user is shared by all replicas and covers password guessing.
- `scripts/envoy/test-limits.sh` tests all of this with real requests.

Redis keeps the sessions, so set its eviction policy to `noeviction` and use a single-node database, not Redis Cluster: the scripts build key names at run time. Each rotation leaves a small spent-token record for the refresh lifetime, so an active session holds about one key per refresh (roughly 1,300 over 14 days at one refresh every 15 minutes). Every key has a TTL, so a free Redis Cloud database, created with `volatile-lru`, would evict refresh tokens once its 30 MB are full and sign members out; with `noeviction` a full database refuses new writes instead. Set Database > Configuration > Data eviction policy to `noeviction` and check it with `docker run --rm -e U="$REDIS_URL" redis:8-alpine sh -c 'redis-cli -u "$U" --no-auth-warning INFO memory | grep maxmemory_policy'` (expected `maxmemory_policy:noeviction`).

Access tokens already issued stay valid until they expire (15 minutes), also after a password change. A password change ends the refresh sessions it can find: a session started before this version was deployed is indexed at its first refresh, and a sign-in that checked the old password at the same moment as the change can still start one. Both are short windows; sign out on other devices if in doubt.

Admin accounts: see 3-2. Terms and consent: see 3-3.

Passwords are hashed with Argon2id in the same format as the Rust services. Hashes made with bcrypt by earlier versions still verify.

Clean up:

```sh
docker compose -f deploy/compose/dev.yml down -v
```

### 3-1a. Google and GitHub sign-in (optional)

Both are off by default; a disabled provider answers 404 on `/api/v1/auth/oauth/<provider>`. Turned on with a key missing, user stops at startup.

| Provider | Turn on with | Also required |
|---|---|---|
| Google | `APP__AUTH__OAUTH__GOOGLE__ENABLED=true` | `..._CLIENT_ID`, `..._CLIENT_SECRET`, `..._REDIRECT_URI` |
| GitHub | `APP__AUTH__OAUTH__GITHUB__ENABLED=true` | `..._CLIENT_ID`, `..._CLIENT_SECRET`, `..._REDIRECT_URI` |

Register the app with the provider (both are free):

- GitHub: Settings > Developer settings > OAuth Apps > New OAuth App. Homepage URL is the web front end origin (`http://localhost:3000` locally). Authorization callback URL is `<web origin>/api/auth/oauth/github/callback`. Leave Enable Device Flow off. After saving, copy the Client ID and press "Generate a new client secret". An OAuth app can list several callback URLs, but create one app per environment (local, production) so each environment has its own secret.
- Google: in the Google Cloud console, set up the OAuth consent screen (in Testing mode only the listed test users can sign in), then Credentials > Create credentials > OAuth client ID > Web application. Add `<web origin>/api/auth/oauth/google/callback` to Authorized redirect URIs (one client can list several).
- The front end starts the sign-in, so the redirect URI is a front-end address. Set the same value in `REDIRECT_URI`. To let more than one client use the same provider app (for example the web front end and a native app), list them separated by commas: the first is the default, and a request names another in `redirectUri`, which must match an entry exactly (RFC 9700 section 4.1.3). Put the same client id in the web front end (`AUTH_GOOGLE_CLIENT_ID`, `AUTH_GITHUB_CLIENT_ID` in `apps/web/.env.local` or the hosting settings). The client secret stays on the back end.
- The front end sends a `state` and a PKCE challenge (S256), checks the `state` on the way back and posts `{"code", "codeVerifier"}`. GitHub has no ID token for OAuth apps, so user reads the numeric account id (`GET /user`) and the primary verified email (`GET /user/emails`, scope `user:email`) and keeps no GitHub token.
- Sign-in needs a verified provider email; without one the answer is 401. The member is chosen in this order:
  1. The member this provider identity is linked to.
  2. The active account with the same email, when that account's email is verified too (`users.email_verified_at`, migration V13): it was created by a provider sign-up, linked a provider with the same email, confirmed the mailed link (3-5c) or reset its password with a mailed code (3-5b). The identity is linked and the member signed in, as Auth0, Firebase and Keycloak do for verified emails.
  3. The active account with the same email whose email was never verified, such as an email and password sign-up that did not confirm its mail yet (3-5c): nothing is linked. The answer is 409 with `provider` and `linkToken`; the identity waits 10 minutes in Redis (`auth:link:<hash>`, the same key and value as the Rust services). Signing in to that account with `{"email", "password", "linkToken"}` links it, and the token answer names it in `linkedProvider`. Linking it automatically would let whoever registered the address first share the provider account: the "pre-account hijacking" attacks (Sudhodanan and Paverd, USENIX Security 2022; OWASP Authentication Cheat Sheet).
  4. A withdrawn account that still holds the email: 409 without `linkToken`, nothing is linked.
  5. Otherwise a new member, with the email marked verified.
- A signed-in member manages the providers:

```sh
curl -s localhost:8080/api/v1/auth/identities -H "Authorization: Bearer $AT"
# {"password":true,"emailVerified":true,"providers":["github"],...}
curl -s -X POST localhost:8080/api/v1/auth/oauth/google/link -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' \
  -d '{"code":"<code>","codeVerifier":"<verifier>","redirectUri":"<the callback>"}'
# 204; 409 if that Google account belongs to another member or another Google account is linked
curl -s -X DELETE localhost:8080/api/v1/auth/identities/github -H "Authorization: Bearer $AT"
# 204; 409 when it is the last way to sign in (no password, no other provider)
```

- A member who signed up with a provider adds an email and password sign-in (the `local` identity) the same way: a code mailed to the account address proves the mailbox (`pwlink:` keys, the recovery code settings), then the password is set. The member row is locked, the `local` identity row written and the password stored in one transaction; the email counts as verified, sessions stay and a notice mail follows. A member with TOTP on also sends `X-MFA-Code`, checked after the mailed code so a typo spends no one-time code.

```sh
curl -s -X POST localhost:8080/api/v1/auth/identities/local/code -H "Authorization: Bearer $AT"
# 202; 409 when a password exists, 429 with Retry-After while the last code is under a minute old, 503 when the mail failed
curl -s -X POST localhost:8080/api/v1/auth/identities/local -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' \
  -d '{"code":"<code from the mail>","password":"a-brand-new-passphrase"}'
# 204; 400 for a wrong or expired code or a password outside 15 to 128 characters,
# 423 right after a password reset, 409 when a password exists
```

  `GET /api/v1/auth/identities` keeps reporting it as `password: true`; `local` is no provider, so it never shows in `providers` and cannot be unlinked.
- Linking while signed in may use a provider account with another email; it verifies the account email only when the emails match.
- Someone who registered another person's email with a password first loses that account once the owner resets the password by mail (3-5b): the reset unlinks every provider of an account whose email was never verified.
- Upgrading removes Apple identities (migration V12), since Sign in with Apple is gone; those members use email and password or another provider.

The keys, routes and answers are the same as in the Rust services.

### 3-1b. Two-step sign-in (TOTP)

A member can add a second factor: a 6-digit code from an authenticator app (Google Authenticator, Microsoft Authenticator, 1Password and others) that changes every 30 seconds (TOTP, RFC 6238[^totp]). Off by default; then `/api/v1/auth/mfa/*` returns 404 and nobody is asked for a code.

```sh
# user, with these in .env (or exported):
#   APP__AUTH__MFA__ENABLED=true  APP__AUTH__MFA__ENCRYPTION_KEY=$(openssl rand -base64 32)

# 1) Start the setup: a new secret, shown once (otpauthUri goes into a QR code)
curl -s -X POST $GW/api/v1/auth/mfa/totp/setup -H "Authorization: Bearer $TOKEN" | jq
# {"secret":"JBSW...","otpauthUri":"otpauth://totp/Blueprint:kim%40example.com?secret=...","expiresIn":600}

# 2) Scan it (or type the secret), then confirm with the first code: TOTP is on,
#    and the 10 recovery codes come back once (keep them somewhere safe)
curl -s -X POST $GW/api/v1/auth/mfa/totp/activate \
  -H "Authorization: Bearer $TOKEN" -H "$JSON" -d '{"code":"123456"}' | jq
# {"recoveryCodes":["7K3M-Q9TZ-...","..."]}

# 3) Sign in again: 403 with an mfaToken instead of tokens (the same for Google and GitHub)
MFA=$(curl -s -X POST $GW/api/v1/auth/signin -H "$JSON" \
  -d '{"email":"kim@example.com","password":"long-enough-passphrase"}' | jq -r .mfaToken)
curl -s -X POST $GW/api/v1/auth/mfa/verify -H "$JSON" \
  -d "{\"mfaToken\":\"$MFA\",\"code\":\"123456\"}" | jq .accessToken

# 4) Sensitive changes need a fresh code in a header: unlinking a provider, turning TOTP off,
#    new recovery codes (the old ones stop working)
curl -s -X POST $GW/api/v1/auth/mfa/recovery-codes \
  -H "Authorization: Bearer $TOKEN" -H "X-MFA-Code: 123456" | jq
curl -s -o /dev/null -w '%{http_code}\n' -X DELETE $GW/api/v1/auth/mfa/totp \
  -H "Authorization: Bearer $TOKEN" -H "X-MFA-Code: 123456"

# 5) Lost phone: a recovery code goes wherever a code goes (verify, X-MFA-Code), once each
curl -s -X POST $GW/api/v1/auth/mfa/verify -H "$JSON" \
  -d "{\"mfaToken\":\"$MFA\",\"code\":\"7K3M-Q9TZ-...\"}" | jq .accessToken
```

How it works, and the choices behind it:

- **Secret**: 20 random bytes from the operating system's CSPRNG (RFC 4226 asks for at least 128 bits and recommends 160[^hotp]), HMAC-SHA-1, 6 digits, 30-second steps: the parameters every app supports. The setup secret waits 10 minutes in Redis (`auth.mfa.enroll-secs`) and becomes active only after a right code, so a secret the member never scanned cannot lock them out.
- **Storage**: columns on `users` (`user/src/main/resources/db/migration/user/postgres/V14__totp_secret.sql`, `V15__totp_state_and_recovery_codes.sql`, read-only fields of `UserEntity`, written by `UserTotpJpaRepository`): `totp_secret_enc`, `totp_key_version`, `totp_enabled_at` (when it was turned on; NULL means off) and `totp_last_used_step`. They stay on `users` because they are one-to-one with the member and read with it at every sign-in. `totp_secret_enc` is `Base64(nonce 12 bytes || ciphertext 20 || tag 16)`, 64 characters, sealed with AES-256-GCM[^gcm] (JDK `AES/GCM/NoPadding`, no extra library) with a fresh random nonce per seal and the member id as additional data, so a value copied to another row does not open. The server needs the secret itself to compute codes, so it can be encrypted but not hashed (RFC 4226 section 7.5 recommends encrypting stored secrets[^hotp]). The keys live only in the environment; a database dump alone reveals no secret. The columns, the table, the Redis keys and the sealed format are the same as in the Rust services, so either backend reads the other's data.
- **Checking a code**: the steps just before and after the current one are accepted for clock drift (RFC 6238 section 5.2), and the comparison runs in constant time. An accepted step is written to `totp_last_used_step` with one conditional `UPDATE` (only if it is later than the stored step), so a code works once even with several user instances, and a code of an earlier step is refused too (RFC 6238 section 5.2: a verifier must not accept the second attempt of the same code[^totp]; NIST SP 800-63B[^nist]). One consequence: after a code is used, the next one is accepted from the following 30-second step. Every attempt is counted before the check, per member, with the sign-in limits (`auth.sign-in`: 5 in 15 minutes, then 429 with `Retry-After`); NIST SP 800-63B requires such a limit[^nist]. The edge also limits `/api/v1/auth` per client address.
- **Recovery codes**: turning TOTP on returns 10 single-use codes once (OWASP[^owasp]); `POST /api/v1/auth/mfa/recovery-codes` replaces them (with a fresh code). Each is 24 Crockford Base32 symbols (120 random bits) shown as `XXXX-XXXX-XXXX-XXXX-XXXX-XXXX`; case, spaces and hyphens do not matter. Table `mfa_recovery_codes` (`MfaRecoveryCodeEntity`) keeps only the SHA-256 of each code and `used_at`: a secret of 112 bits or more may be stored with a plain approved hash, while a shorter one would need a salted password hash (NIST SP 800-63B, look-up secrets[^nist]). `GET /api/v1/auth/identities` returns `recoveryCodesLeft`. Turning TOTP off deletes them.
- **Sign-in**: when the password (or the provider) is right and the member has TOTP on, the answer is 403 `application/problem+json` with `mfaToken` (32 random bytes; Redis keeps only its SHA-256, 5 minutes, `auth.mfa.challenge-secs`) instead of tokens. `POST /api/v1/auth/mfa/verify` trades it with a right code for the usual token pair; the token works once. A `linkToken` sent with the password is applied only after the code, so a password alone links nothing.
- **Step-up**: changing the password, adding an email and password sign-in, unlinking a provider, turning TOTP off and new recovery codes ask a member with TOTP on for a fresh code (or a recovery code) in `X-MFA-Code` (OWASP: ask for the second factor again before sensitive changes[^owasp]). A header and not a body, because content in a DELETE request has no defined meaning (RFC 9110 section 9.3.5). A missing code answers 403 with problem type `urn:blueprint:problem:mfa-code-required`, a wrong or used one `urn:blueprint:problem:mfa-code-wrong`. Members without TOTP are not asked; the client shows a confirmation instead. Changing the nickname is not guarded (low risk).
- **Status**: `GET /api/v1/auth/identities` also returns `totpAvailable` (the server offers TOTP), `totpEnabled` (this member has it on), `recoveryCodesLeft` and `adminTotpRequired` (an admin whose tokens wait for TOTP, 3-2).
- **Keys**: `APP__AUTH__MFA__ENCRYPTION_KEY` (32 bytes in Base64) is the current key and `APP__AUTH__MFA__KEY_VERSION` (default 1) its version, written to `totp_key_version` with every secret it seals. `APP__AUTH__MFA__PREVIOUS_KEYS` lists retired keys as `<version>:<key>`, comma-separated, that still open older secrets. Each secret opens with the key of its recorded version. Enabled without a current key, or with a malformed version, a key of another length or a repeated version, user stops at startup.
- **Rotating the key**: NIST SP 800-57 Part 1 asks for a limited cryptoperiod per key; a retired key may still decrypt during the transition, and then should be destroyed once nothing depends on it[^keymgmt]. Rotate on a schedule (for example yearly) and at once if a key may have leaked:

  ```sh
  # 1) In .env (or .env.k8s / .env.prod), keep the old key readable and add a new current one
  APP__AUTH__MFA__PREVIOUS_KEYS=1:<old key>        # add to any older entries
  APP__AUTH__MFA__ENCRYPTION_KEY=$(openssl rand -base64 32)
  APP__AUTH__MFA__KEY_VERSION=2                    # higher than every version in use
  # 2) Deploy user. New secrets are sealed with version 2; old ones still open.
  # 3) Seal every older secret again with the current key (safe to run again)
  java -jar user/build/libs/user-*.jar reencrypt-totp   # Kubernetes: the user image with the argument reencrypt-totp
  # fly.io (native image only): the same through the internal API, as the purge in 3-5
  #   POST /internal/v1/users/reencrypt-totp  authorization: Bearer $APP__ADMIN__JOB_TOKEN
  #   answers {"resealed":n,"failed":0,"keyVersion":2}
  # 4) When failed is 0, clear PREVIOUS_KEYS and deploy again: the old key is no longer needed
  APP__AUTH__MFA__PREVIOUS_KEYS=
  ```

  `reencrypt-totp` reads members whose `totp_key_version` differs from the current one in batches of 100 and writes each new value only if the row still holds the old one. The command exits with 1, naming no secret, when a secret's version has no configured key. A key that is lost cannot be recovered: those members turn TOTP on again (see "Lost phone").
- **Lost phone**: a recovery code signs in once, and with it the member can turn TOTP off or get new codes. Without codes, an operator turns TOTP off for the member after checking who they are: `UPDATE users SET totp_secret_enc = NULL, totp_key_version = NULL, totp_enabled_at = NULL, totp_last_used_step = NULL WHERE id = '<member id>'; DELETE FROM mfa_recovery_codes WHERE user_id = '<member id>';`. Account recovery (3-5) and a password reset (3-5b) by mail do not turn TOTP off, so mail alone never bypasses the second factor.
- Turning TOTP on or off does not end the member's other sessions. Turning the feature off (`APP__AUTH__MFA__ENABLED=false`) stops asking everyone for codes; the stored secrets stay and apply again when it is turned back on.

[^totp]: RFC 6238, TOTP: Time-Based One-Time Password Algorithm. https://www.rfc-editor.org/rfc/rfc6238
[^hotp]: RFC 4226, HOTP: An HMAC-Based One-Time Password Algorithm, section 4 (shared secret length), section 7.5 (managing shared secrets) and appendix D (test values). https://www.rfc-editor.org/rfc/rfc4226
[^gcm]: NIST SP 800-38D, Recommendation for Block Cipher Modes of Operation: Galois/Counter Mode (96-bit nonces, never reused under one key). https://csrc.nist.gov/pubs/sp/800/38/d/final
[^nist]: NIST SP 800-63B, Digital Identity Guidelines: Authentication and Lifecycle Management, OTP verifiers (one acceptance per code, approved cryptography), look-up secrets (section 3.1.2: single use, a plain approved hash from 112 bits) and rate limiting. https://pages.nist.gov/800-63-4/sp800-63b.html
[^owasp]: OWASP Multifactor Authentication Cheat Sheet. https://cheatsheetseries.owasp.org/cheatsheets/Multifactor_Authentication_Cheat_Sheet.html
[^keymgmt]: NIST SP 800-57 Part 1 Rev. 5, Recommendation for Key Management: General, section 5.3 (cryptoperiods) and section 7 (key states: a deactivated key may still process protected data; destroy it when no longer needed). https://csrc.nist.gov/pubs/sp/800/57/pt1/r5/final

### 3-2. Admin accounts

There is no default admin account and no API that grants the role. Pick one of three ways; the member signs in again (or refreshes) and the access token gets `"role":"admin"`. While MFA is on (`APP__AUTH__MFA__ENABLED`, 3-1b), the token carries the role only once the admin has turned TOTP on: until then the admin signs in as an ordinary member and `GET /api/v1/auth/identities` answers `adminTotpRequired: true`. With TOTP on, every sign-in asks for a code before the role is given (OWASP: MFA for administrative accounts). Each refresh decides again, so an admin who turns TOTP off loses the role at the next refresh. With MFA off server-wide the role is carried as before.

1. Promote a member who has signed up (the usual way, any environment). The script reads the user database URL from `APP__DATABASE__URL` and uses `psql` or `mysql`, or the database's Docker image when the client is not installed.

   ```sh
   scripts/db/grant-admin.sh alice@example.com                     # APP__DATABASE__URL
   scripts/db/grant-admin.sh --revoke alice@example.com
   ```

   Expected: `granted admin to alice@example.com`. An unknown, withdrawn or suspended member prints `no such member: ...` and exits 1. Revoking takes effect at once in user's admin API, and elsewhere when the member's access token expires (`APP__AUTH__JWT__ACCESS_TTL_SECS`, 15 minutes by default); refreshing reads the role again.

   The script reads only `APP__DATABASE__URL`, so the password stays off the command line and out of the shell history. It works in the schema the URL names (`currentSchema`, which the deploy scripts add as `<prefix>_user`) and requires TLS for a database that is not on this machine. For fly.io (or `.env.k8s`), build the URL the way the deploy scripts do, in a subshell:

   ```sh
   ( envfile=.env.prod prefix=<prefix>; . scripts/lib/spring-env.sh
     APP__DATABASE__URL="$(with_schema "$(val USER_DATABASE_URL)" "${prefix}_user")" scripts/db/grant-admin.sh alice@example.com )
   ```

2. Create the first admin at startup, for a fresh deployment. Set both `APP__ADMIN__BOOTSTRAP_EMAIL` and `APP__ADMIN__BOOTSTRAP_PASSWORD` in `.env.prod` or `.env.k8s` (never in the repository) and deploy. user creates that admin only while no admin exists and the email is not a member yet; it never changes an existing member. Only one of the two set, a bad email or a password outside 15 to 128 characters stops user at startup. Then remove the pair: empty both lines and redeploy on Kubernetes; on fly.io also run

   ```sh
   fly secrets unset APP__ADMIN__BOOTSTRAP_EMAIL APP__ADMIN__BOOTSTRAP_PASSWORD -a <prefix>-user
   ```

   because an empty value in `.env.prod` does not remove a secret that is already set; the machines restart without it. On Kubernetes the rollout removes it from the pods. Until the pair is removed, user logs a warning at every start.

3. Local profile only: a seed admin. When the database is on this machine (`localhost`) and has no members at all, user creates `admin@example.com` with a random password and prints it once to stderr, outside the log pipeline:

   ```text
   seed admin admin@example.com password: ...
   ```

   This is a compromise for local development: run on your machine, since a container's stderr ends up in its logs (in compose the database host is `postgres`, so the seed is skipped with a warning). It is on for the local profile (`admin.local-seed` in `application.yml`; `APP__ADMIN__LOCAL_SEED=false` turns it off), and a start with it on and any other profile active fails. Lost the password? Promote another member with the script, or empty the local database.

#### What an admin can do to members

`$ADMIN` is an admin's access token, `$ID` a member's id.

```sh
curl -s -X POST localhost:8080/api/v1/admin/members/search -H "Authorization: Bearer $ADMIN" \
  -H 'Content-Type: application/json' -d '{"q":"alice","status":"active","sort":"createdAt,desc"}' | jq
curl -s -o /dev/null -w '%{http_code}\n' -X POST localhost:8080/api/v1/admin/members/$ID/suspend \
  -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' -d '{"reason":"spam"}'
curl -s "localhost:8080/api/v1/admin/audit/members?targetId=$ID" -H "Authorization: Bearer $ADMIN" | jq
```

Expected: the member, `204`, and one `member.suspend` entry with the reason. `unsuspend` and `withdraw` work the same way.

- A suspended member cannot sign in (403 after the right password, 401 after a wrong one), refresh, reset the password or restore a withdrawn account, and gets no comment mail or push. Posts and comments stay.
- A withdrawn member can restore the account within the retention period, also after an admin withdrew it, and once purged can sign up again with the same email. To keep someone out, suspend and do not withdraw.
- An admin cannot change the own account or another admin here: revoke the role with the script first.
- Every change needs a reason and is kept in `admin_audit_log`, which the database refuses to update or delete. Write no names or contact details in a reason. To remove old entries, the owner of the database drops the trigger first. The script and the startup admin leave no entry, and looking at members is not recorded.
- To shut out an admin at once: revoke the role with the script, then have another admin suspend the member. The first step stops the old token in user's admin API, the second everywhere. Lift the suspension after 17 minutes: the access token lifetime (15 minutes) and the clock skew the edge allows.
- Turn on two-step sign-in (3-1b) for every admin.
- A rollback to a release from before suspensions lets suspended members in until the newer release is back; the data stays.

#### What an admin can do to posts, comments and files

`$POST` is a post's id.

```sh
curl -s "localhost:8080/api/v1/admin/posts?status=visible&q=sale" -H "Authorization: Bearer $ADMIN" | jq
curl -s -o /dev/null -w '%{http_code}\n' -X POST localhost:8080/api/v1/admin/posts/$POST/hide \
  -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' -d '{"reason":"advertising"}'
curl -s -o /dev/null -w '%{http_code}\n' localhost:8080/api/v1/posts/$POST
curl -s "localhost:8080/api/v1/admin/audit/content?targetId=$POST" -H "Authorization: Bearer $ADMIN" | jq
```

Expected: the posts with "sale" in the title, `204`, `404`, and one `post.hide` entry with the reason. `POST …/unhide` with a reason shows the post again; `DELETE /api/v1/admin/posts/{id}` removes it with its comments for good and takes no reason, so hide it first when the reason matters.

- `PUT /api/v1/admin/posts/{id}` with `title` and `content` replaces the text of anyone's post, also a hidden one, which stays hidden. The author stays the same, and the `post.edit` entry names what changed but not the old text.
- A hidden post is missing for everyone but administrators: the lists, the search, its comments, and its author, who can neither edit nor delete it. Its images still open at their own addresses: remove those files too.
- `GET /api/v1/admin/comments` lists comments by `postId`, `authorId`, `status` and text, and `DELETE /api/v1/admin/comments/{id}` removes one. A removed post takes its comments along; they count as deleted.
- `GET /api/v1/admin/files` lists files by `ownerId` and `status`, and `DELETE /api/v1/admin/files/{id}` deletes the object, then the record (503 and no change when file storage is off or fails). Posts that show the file keep a broken image. An upload address works for up to 2 hours, also after the removal: the sweep (3-4) deletes a file uploaded again within 3 and a half hours of its creation, and repeating the request deletes it at once. Suspending the uploader stops new addresses only.
- board knows an admin by the token alone (403 without the `admin` role, or when the admin withdrew or is suspended; 503 when board cannot reach Redis). A client-sent `x-user-role` is dropped at the edge, so only the token's claim counts.
- A rollback to a release from before hiding shows hidden posts until the newer release is back; the data stays.

### 3-3. Terms and consent

Terms (`TOS`, `PRIVACY`, `MARKETING`) are rows in the user database, published by an admin (3-2). There is no way to change or delete a version, and the database refuses to update a published row, so every consent keeps pointing at the text the member saw. To correct one, publish a new version.

```sh
curl -s -X POST localhost:8080/api/v1/admin/terms -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d '{"kind":"TOS","version":"2026-12","title":"Terms of Service","content":"...","required":true}' | jq
curl -s "localhost:8080/api/v1/admin/terms?kind=TOS" -H "Authorization: Bearer $ADMIN" | jq
```

Expected: the version, in effect at once. With `"effectiveAt":"2027-01-01T00:00:00+09:00"` it takes effect then; until that time `GET /api/v1/terms/TOS/versions` already shows it, as advance notice, and `GET /api/v1/terms` does not. A version or an effective time the kind already has answers 409, a time in the past or from 2038 on 400. Rows inserted with SQL work too but leave no entry in the audit log.

The text of a version is meant to be Korean: readers get it marked `ko`. An admin can add an English translation, once per version; like the version, it cannot be changed, so a wrong one is corrected by publishing a new version:

```sh
TOS=$(curl -s "localhost:8080/api/v1/admin/terms?kind=TOS" -H "Authorization: Bearer $ADMIN" | jq -r '.items[0].id')
curl -s -X POST "localhost:8080/api/v1/admin/terms/$TOS/translations" -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d '{"locale":"en","title":"Terms of Service","content":"..."}' | jq
curl -s "localhost:8080/api/v1/terms?locale=en" | jq '.[] | {kind, locale, title}'
```

Expected: 201, then 409 for a second one. A version without a translation comes in the original, and `locale` in the answer says which text it is.

| Call | Body | Answer |
|---|---|---|
| `GET /api/v1/terms?locale` | | versions in effect, public |
| `GET /api/v1/terms/{kind}/versions?locale` | | every version of `TOS`, `PRIVACY` or `MARKETING`, newest first |
| `GET /api/v1/users/me/consents?locale` (token) | | `{items: [{terms, agreed, answeredAt}], pendingRequired}` |
| `POST /api/v1/users/me/consents` (token) | `{answers: [{termsId, agreed}], locale?}` | 204; 409 for withdrawing a required version or a concurrent answer |
| `GET /api/v1/users/me/consents/history?page&size` (token) | | `{items, page, size, totalElements}`, newest first |

Every answer is a new history row that is never changed (GDPR Art. 7(1): the service can show who agreed to which version, and when). The row keeps the language of the text the member saw, from the `locale` that sign-up and the answer give (`terms_consents.locale`; NULL means the original). An answer equal to the current one adds no row; a request lists at most 16 terms ids. `pendingRequired` lists required versions the member has not agreed to, such as a new version or anything after an OAuth sign-up (OAuth sign-up collects no consent; the client asks after the first sign-in). Deleting the account is the way out of a required version.

### 3-4. File uploads

board signs an upload; the client sends the bytes straight to the store, then asks board to check them. The bytes never pass through board or the edge. Off by default: the file endpoints answer 503.

1. Pick a store and set the keys in `.env`, `.env.k8s` or `.env.prod`:

   | Store | Keys |
   |---|---|
   | Supabase Storage | `APP__STORAGE__PROVIDER=supabase`, `APP__STORAGE__SUPABASE__URL=https://<ref>.supabase.co`, `APP__STORAGE__SUPABASE__SECRET_KEY` (Project Settings > API Keys > Legacy: the `service_role` key; Storage refuses `sb_secret_` keys from a server) |
   | AWS S3 | `APP__STORAGE__PROVIDER=s3`, `APP__STORAGE__S3__REGION`, and `APP__STORAGE__S3__ACCESS_KEY_ID` with `APP__STORAGE__S3__SECRET_ACCESS_KEY` (both empty: the AWS default credential chain, such as an IAM role) |
   | S3-compatible (MinIO, Supabase's S3 endpoint) | as AWS S3, plus `APP__STORAGE__S3__ENDPOINT` (path-style URLs). For Supabase's S3 endpoint also set `APP__STORAGE__PUBLIC_BASE_URL=https://<ref>.supabase.co/storage/v1/object/public/<bucket>` |

   Then `APP__STORAGE__BUCKET=<bucket>` and `APP__STORAGE__ENABLED=true`. On Supabase, also limit the bucket (Storage > bucket > Edit) to the allowed MIME types below and 10 MB, so the store refuses anything else at upload: a Supabase signed URL binds only the path. The bucket must be public: files are served from `APP__STORAGE__PUBLIC_BASE_URL` (a CDN), or by default from the store's public address. For a browser upload to S3, the bucket's CORS rules must allow `PUT` from the web origin with the headers `Content-Type`, `Content-Disposition` and `If-None-Match`. Storage on with a needed key empty, a publishable Supabase key, or a Supabase URL, S3 endpoint or public base URL that is not https (except this machine) stops board (or user, for profile photos) at startup with the reason. The keys stay on the server; the client only sees signed URLs.

   On fly, apply the keys by redeploying board (the fly workflow, or `scripts/fly/deploy.sh board`). In a multi-container machine a secret reaches the app container only if the machine config names it; `fly secrets set` alone stores the value but the app never sees it, and the file endpoints keep answering 503 "file storage is off".

2. The flow (a token is required; PNG, JPEG, GIF, WebP and PDF, up to 10 MB):

   ```sh
   # 201 {"fileId","uploadUrl","method":"PUT","headers":{"Content-Type":"image/png",...},"expiresIn","url"}
   curl -s -X POST localhost:8080/api/v1/files/presign -H "Authorization: Bearer $AT" \
     -H 'Content-Type: application/json' -d '{"fileName":"a.png","contentType":"image/png","size":1234}'
   # Send every header from "headers"; on S3 they are signed, and If-None-Match: * stops a second upload.
   curl -X PUT -H 'Content-Type: image/png' -H 'Content-Disposition: inline' -H 'If-None-Match: *' \
     --data-binary @a.png "$UPLOAD_URL"
   # 200 {"fileId","fileName","mimeType","size","url"}
   curl -s -X POST localhost:8080/api/v1/files/presign/$FILE_ID/callback -H "Authorization: Bearer $AT"
   curl -s -X DELETE localhost:8080/api/v1/files/$FILE_ID -H "Authorization: Bearer $AT"   # 204
   ```

   The callback reads the size, the stored Content-Type and the first bytes of the object. An object over 10 MB (413), of another size than signed (400), or whose stored type or content is not the signed type (415) is removed. A missing file, an object not uploaded yet, or someone else's file answers 404 on the callback and on delete. All three calls first check that the caller has not withdrawn, as writing a post does: `403` for a withdrawn member, `503` when board cannot reach Redis. The signed URL expires after `expiresIn` seconds: 5 minutes on S3, 2 hours on Supabase.

   While storage is on, board removes every 30 minutes the pending files (records and objects) that were not confirmed within 3 hours, deleted ones included, so an upload to the URL of a deleted file goes too. A record goes only after its object, so a failed object delete is retried. The recorded store is informational: switching `APP__STORAGE__PROVIDER` does not move existing files. This is a compromise of the public bucket: an uploaded object can be fetched by its URL before the callback checks it, until that sweep. A production setup uploads to a private bucket or prefix and copies the object to the public one after the check.

#### Profile photos

`GET /api/v1/users/me` answers `avatar: {"url","source"}`, or null: the photo the member uploaded, or else the photo link of the provider linked last (Google `picture`, GitHub `avatar_url`; only links to the providers' own image hosts are shown). A link is refreshed at each sign-in with that provider and goes when it is unlinked.

`PUT /api/v1/users/me/avatar` takes the image itself (WebP or JPEG, square, at most 512 pixels a side and 512 KB); `DELETE` on the same path removes it. These bytes do pass through the edge and user: they are small, and user keeps only what a decoder needs before it stores them, without EXIF (location), XMP, comments and thumbnails. A member has one object, `avatars/<random id>`, which a new photo replaces; the `v` in the address changes, and the object is stored with `Cache-Control: max-age=3600`.

user has a store of its own, set with the same `APP__STORAGE__*` keys (a public bucket that allows `image/webp` and `image/jpeg` up to 512 KB). In `.env.prod` they are named `USER_STORAGE__*`, and the deploy scripts pass them to user as `APP__STORAGE__*`. While it is off, uploads answer 503 and provider photos still show.

The row of an upload (`user_avatars`) is written before its file and deleted after it, so a file can always be found again, except one whose upload timed out and finished only after the member deleted the photo. A purge deletes the member first, then the files of purged members. A file that cannot be deleted keeps its row, is logged as `photos of purged members not deleted`, and is tried again by the next purge.

### 3-5. Withdrawal and the purge

`DELETE /api/v1/users/me` withdraws the member: sign-in, refresh and member lookups stop at once, every refresh session ends, and the admin role is dropped (a restore does not bring it back). The personal data stays for the retention (`retention.withdrawn-member-days`, 30 days), so the member can come back; then the purge deletes the member with its providers, push subscriptions, recovery codes and consents. Until then the email stays taken: a new sign-up with it answers 409 `ACCOUNT_RECOVERY_REQUIRED`.

A withdrawn member restores the account in one of two ways, both only within the retention, and both end the sessions from before the withdrawal:

| Way | Calls |
|---|---|
| With an access token issued before the withdrawal (15 minutes) | `POST /api/v1/users/me/restore`: 204, 404 when not withdrawn or past the retention, 409 or 503 as below |
| By mail, without a token | `POST /api/v1/users/recovery/request {email}` (202 for any well-formed email), then `POST /api/v1/users/recovery/confirm {email, code}` (204, the same 400 for every failure of the code, 409 or 503 as below). Needs mail (3-5a) |

Calling restore on an account that is not withdrawn answers 404 and still ends its sessions. Withdrawing again with a token from before answers 404. A withdrawal, restore, recovery, password reset or administrator's change of the same member that arrives while another is running answers 409 (a recovery confirm has used one of the code's checks by then); retry it. When Redis does not answer, these calls answer 503. Mail recovery sends a code only while the account is within the retention. The code has 8 letters, lives 10 minutes and allows 5 checks; a new code for the same email is issued at most once a minute and does not grant new checks, and once the checks are used up no code is mailed until the count expires (at most 10 minutes later) (`APP__RECOVERY__*`). COMPROMISE: someone who knows a withdrawn member's email can keep that member's recovery locked this way, as with the sign-in lock. Redis keeps only hashes of the email and the code, with the same keys as the Rust services. Upgrading from a version that read `RECOVERY_*` and `NOTIFICATION_POST_URL_BASE`: rename them to `APP__RECOVERY__*` and `APP__NOTIFICATION__POST_URL_BASE`; a code issued just before the upgrade no longer matches, so the member asks for a new one.

The purge is one use case with two entry points, both idempotent and working in batches of 500:

| Where | How it runs |
|---|---|
| Kubernetes | CronJob `user-purge-withdrawn` (Helm `services.user.jobs.purge-withdrawn`, 03:30 UTC) runs the user image as `purge-withdrawn`: the context starts without a web server or event consumer, purges and exits |
| Any machine with the database | `java -jar user/build/libs/user-*.jar purge-withdrawn` (same settings as the service, JWT key included). Local and Compose runs purge only this way. The command needs the JVM image; the native image (fly only) uses the API below |
| fly.io, or any scheduler outside the cluster | `POST /internal/v1/users/purge-withdrawn` with `authorization: Bearer $APP__ADMIN__JOB_TOKEN` answers `{"purged": n}`. Off (404) while the token is empty; the edge never routes `internal` paths |

On fly.io there is no CronJob. COMPROMISE: `.github/workflows/purge-withdrawn.yml` runs daily on GitHub, opens `fly proxy` to `<prefix>-user.flycast` and calls the internal API. It reads `FLY_API_TOKEN`, `FLY_APP_PREFIX` and `APP__ADMIN__JOB_TOKEN` from the repository secret `ENV_PROD` (the whole `.env.prod`, see [deploy-fly.md](deploy-fly.md)); without that secret the run is skipped, and with it but without the tokens the run fails, so a missed purge shows as a failed workflow. GitHub may start a scheduled run late and turns schedules off in a repository with no activity for 60 days; a late run only deletes later.

What the purge leaves: board posts, comments and files keep the member's id (pseudonymous, no profile behind it), and Redis keys with the member id or email expire on their own TTL (recovery codes in 10 minutes, spent refresh tokens in 14 days).

### 3-5a. Mail

`APP__MAIL__ENABLED=true` turns mail on and `APP__MAIL__PROVIDER` picks how it is sent. `APP__MAIL__FROM` is the sender, an address or `Name <address>`; quote the second form (`APP__MAIL__FROM='Blueprint <noreply@mail.example.com>'`), because `. ./.env` reads the file as shell. Mail on with a setting of the provider missing stops user at startup.

| Provider | Settings | Limits |
|---|---|---|
| `resend` (default), HTTPS API | `RESEND_API_KEY` (a key with sending access only) and `APP__MAIL__FROM` on a domain verified in Resend | Free plan: 100 mails a day, 3,000 a month |
| `gmail`, SMTP on port 587 with STARTTLS | `GMAIL_SMTP_EMAIL` and `GMAIL_APP_PASSWORD` (Google Account > Security > App passwords, needs 2-Step Verification; write the 16 letters without the spaces Google shows). The sender falls back to the account | About 500 mails a day per account |

- **A deployment that already sends through Gmail must set `APP__MAIL__PROVIDER=gmail`**, or user refuses to start without `RESEND_API_KEY`.
- Resend domain: use a subdomain such as `mail.example.com`, so the reputation of this mail stays apart from the main domain's. Add the DKIM, SPF and DMARC records Resend shows on that subdomain only.
- COMPROMISE: the Resend quota is shared by all mail. One registered email asked for a code every minute uses up a free day in about 100 minutes; until 00:00 UTC no code or notice goes out, while the API still answers 202. user logs the error `mail quota exceeded` with `quota=daily` or `quota=monthly`: alert on it. Then wait for the reset, move to a paid plan, or switch to `gmail` for the time being.
- Off, nothing is sent, so a recovery or a password reset cannot be finished locally without a mail account.

### 3-5b. Password reset by mail

A member who forgot the password resets it while signed out with a code mailed to the address (mail on, see 3-5a):

```sh
curl -s -o /dev/null -w '%{http_code}\n' -X POST $GW/api/v1/users/password-reset/request \
  -H 'content-type: application/json' -d '{"email":"kim@example.com"}'    # 202
curl -s -o /dev/null -w '%{http_code}\n' -X POST $GW/api/v1/users/password-reset/confirm \
  -H 'content-type: application/json' \
  -d '{"email":"kim@example.com","code":"<code>","newPassword":"another-long-passphrase"}'    # 204
```

- **Request**: 202 for any well-formed email; only an active member with a password gets a mail. A member who signs in with a provider only has no password to reset.
- **Code**: the same rules as the recovery code (3-5, `APP__RECOVERY__*`), under its own Redis keys (`pwreset:`), so neither code works for the other. COMPROMISE: someone who knows an email can ask for a code and spend its checks, which keeps new codes back for at most 10 minutes; signing in with the current password still works.
- **Confirm**: 204 stores the password, ends every session, lifts the sign-in lock of the email and mails a notice. A wrong email or code always answers the same 400; a password outside the policy answers 400 without using a check. 409 means that another change to the account was running or had just finished: ask for a new code if the old one no longer works. 503 means that Redis did not answer and the password did not change.
- **Unverified email**: the code proves that the member owns the address, so the email becomes verified. If it was not verified before, every linked provider is removed, since whoever signed up with the address first may have linked their own. The log line `password reset by mail code` has the count in `identities_removed`. The member links providers again from the profile.
- **Hold**: an access token issued before the reset works until it expires. For that time plus 120 seconds (17 minutes by default, Redis key `auth:reset-hold:<member id>`), linking a provider and turning TOTP on answer 423 with `Retry-After`. Signing in is not affected.
- **TOTP stays on**, so mail alone never bypasses the second factor. If someone else turned it on before the owner's reset, the owner still cannot sign in. After checking who the owner is, an operator turns TOTP off with the SQL under "Lost phone" (3-1b) and runs `DELETE FROM user_identities WHERE user_id = '<member id>' AND provider <> 'local';`. The owner then resets the password once more at once, which ends the sessions left over, and the operator checks that neither came back in between.
- COMPROMISE: a sign-in that had passed the old password just before the reset was stored can still finish: one at the same moment, and one waiting for its TOTP code (up to 5 minutes, and only with a right code). A password change has the same limit. Ending these needs a per-member session generation that both backends check.

### 3-5c. Email verification

An email and password sign-up mails a link to the address (mail on, see 3-5a). The web page it opens reads the token from the link and confirms it as the signed-in member:

```sh
curl -s -o /dev/null -w '%{http_code}\n' -X POST $GW/api/v1/users/me/email-verification/confirm \
  -H "Authorization: Bearer $TOKEN" -H 'content-type: application/json' -d '{"token":"<token>"}'    # 204
curl -s -o /dev/null -w '%{http_code}\n' -X POST $GW/api/v1/users/me/email-verification \
  -H "Authorization: Bearer $TOKEN"    # 202: mails a new link; 429 within a minute of the last one
```

- **Why the member must be signed in**: a verified email lets a provider account with the same email link itself (3-1a). If the link alone were enough, the owner of an address could verify an account that someone else registered with it. Signed in, only someone who can sign in to the account can confirm. The owner of the address takes such an account over with a password reset (3-5b).
- **Link**: `<APP__NOTIFICATION__POST_URL_BASE>/verify-email#token=<token>`. The token is in the fragment, so it reaches no server log. It lives 24 hours and Redis keeps only its hash (`emailverify:token:<hash>`).
- **Confirm**: 204 marks the email verified, also when it already was. An unknown or expired token, or one mailed to another member, answers the same 400. 503 means that Redis did not answer; the same link still works.
- **Limits**: one mail a minute and five a day per member, and `APP__MAIL__VERIFICATION_DAILY_LIMIT` (50) a day for all members together, counted per UTC day. Over a limit, asking again answers 429 with `Retry-After`. COMPROMISE: many sign-ups can use up the shared limit, so a sign-up after that gets no mail and its member asks for a link the next day; password resets keep the rest of the mail quota, and an unverified member can use everything else.
- A sign-up answers 201 whatever happens to its mail: a failed or refused mail is logged with the member id. Provider sign-ups get none, since the provider verified the email.
- `scripts/e2e/smoke.sh` signs up too. Against an environment with mail on, set `SMOKE_EMAIL` to a mailbox that takes plus addresses (`name+tag@domain`), also as the repository secret for the fly workflow; the default `example.com` address accepts no mail.

### 3-5d. Language of a member

Each member has a `locale` (`ko`, the default, or `en`) that decides the language of their mail and push notifications. `POST /api/v1/users` and the first sign-in with a provider take an optional `locale`; `PATCH /api/v1/users/me` with `{"locale":"en"}` changes it, and an unknown value is a 400. To add a language, add a value to `SupportedLocale` in `user` (the compiler then names every text that lacks it) and a folder of templates in `user/src/main/resources/templates/mail`.

### 3-5e. Notification inbox

A comment also leaves a notification for the post's author, in `notifications` of the user database. A comment on one's own post leaves none, and an event delivered twice leaves one.

| Call | Answer |
|---|---|
| `GET /api/v1/users/me/notifications` | the latest 50, newest first; `readAt` is null while unread |
| `POST /api/v1/users/me/notifications/read {ids}` | 204, also for unknown ids; 400 for none or more than 50 |

### 3-6. Web push

The browser subscribes with the Push API and sends `PushSubscription.toJSON()` to user, with the member's token:

| Call | Answer |
|---|---|
| `POST /api/v1/users/me/push-subscriptions {endpoint, keys: {p256dh, auth}}` | 201 |
| `DELETE /api/v1/users/me/push-subscriptions?endpoint=` | 204, also for an unknown endpoint |

user sends only to `https` endpoints of the known push services (FCM, Mozilla, Windows, Apple; `PushSubscribeCommand.PUSH_SERVICE_HOSTS`), so a client cannot make the server call another address. An endpoint on another host or port, with credentials or whitespace, or over 500 characters, and keys of the wrong size answer 400; a withdrawn member answers 404. Subscribing an endpoint again moves it to the caller with the new keys (COMPROMISE: browsers shared between accounts; whoever learns an endpoint URL can take it over). A member keeps the latest 20 subscriptions; older ones are deleted. A comment pushes `댓글이 달렸어요` to the post author's latest 10 subscriptions at once (payload `{"title","body","url"}`, `url` the post's path `/posts/{id}` on the web origin, which the web app's service worker opens on click), next to the mail and independent of it; a withdrawn member gets no push. There is no test-send endpoint: to see a push arrive, comment on the member's post from another account, or run the unit tests. A push service answering 404 or 410 means the subscription is gone, so user deactivates it; any other failure (a wrong VAPID key answers 403) is logged and the subscription kept. Messages use `aes128gcm` (RFC 8291) and VAPID (RFC 8292), the same as the Rust services; redirects from a push service are not followed.

To send, set `APP__PUSH__ENABLED=true` with a VAPID key pair in `VAPID_PUBLIC_KEY` and `VAPID_PRIVATE_KEY`, and optionally a contact in `APP__PUSH__SUBJECT` (`mailto:` or `https://`, default `mailto:admin@example.com`). `npx web-push generate-vapid-keys` prints a pair in the expected form. Push on with a key missing, keys that do not form a pair, or another subject form stops user at startup. Off, user logs `Web push is off` instead of sending.

### 3-7. Author nicknames and photos (copy of user's data)

Posts and comments carry `authorNickname` and `authorAvatarUrl`, the author's current nickname and the address of the photo shown (null without one). board does not call user for it: user records every member change (sign-up, nickname change, another photo shown, withdrawal, restore, purge) as a `user.member.changed` event in its outbox, in the same transaction as the change, and board keeps a copy of each member's public profile in its own table `member_profiles` (Event-Carried State Transfer: the event carries the data, so board never asks user). The copy is a local replica of user's data that only board's query side reads: it joins them into the post and comment views. Each event carries the whole snapshot and a version (`users.profile_version`) that grows by one per change; board keeps a snapshot only if its version is higher than the stored one, so redelivered or reordered events change nothing. The events, the table and the rules are the same as the Rust services'.

```sh
curl -s -X PATCH localhost:8080/api/v1/users/me -H "Authorization: Bearer $AT" \
  -H 'content-type: application/json' -d '{"nickname":"lee"}'      # 200, the member with the new nickname
curl -s localhost:8080/api/v1/posts | jq '.items[0].authorNickname'  # "lee", a moment later
```

- **Eventual consistency**: the new nickname shows once the relay (every `events.relay-interval-ms`) and board's consumer have passed it on, normally within a few seconds. If board is stopped (fly.io stops it when idle), the events wait in its queue and apply when it starts.
- Both are `null` when the author withdrew (until a restore), was purged, or is not in the copy yet. The front end then shows a placeholder.
- The access token keeps the old `nickname` claim until the next refresh.
- **Filling a new copy**: board's table starts empty, so authors who signed up before it existed have no nickname, and those whose last event is older than the photo field have no photo. Run once, after every user and board instance runs the new release (an older board drops the photo of an event it handles), against user's database: `java -jar user/build/libs/user-*.jar republish-members` (Kubernetes: run the user image with the argument `republish-members`), or, where only the native image runs (fly.io), `POST /internal/v1/users/republish-members` with `authorization: Bearer $APP__ADMIN__JOB_TOKEN` (answers `{"batches": n}`, as the purge API in 3-5). It records every member's snapshot again and the relay publishes them; running it twice is harmless. A member purged while an older board still ran can keep the address in the copy: `UPDATE member_profiles SET avatar_url = NULL WHERE status = 'deleted'` on board's database clears it.
- Only the nickname and the photo's address cross the service boundary: email and other personal data stay in user. After a purge, earlier events with them remain in user's outbox until `events.outbox-retention-days` and in a dead-letter queue until someone empties it. If board dead-letters a member's `deleted` event, replay it from `user.events.dlq` (RabbitMQ management UI, "Move messages"); `republish-members` cannot resend it because the member is gone.
- A nickname is 1 to 50 characters, without control characters or ones that render blank (zero-width, bidirectional controls, Hangul fillers, variation selectors and the like), so it cannot disguise itself as another name. user V11 removes such characters from existing nicknames, cuts longer ones to 50 characters and gives an empty one `member`. An OAuth member starts with the provider's name, or `member` without a usable one; the email is never used, since the nickname is public.
- Each member event costs about five statements, so `republish-members` suits an operations run, not a request path; a one-shot run sends up to 5,000 events before it exits and the serving process sends the rest.

### 3-8. Post search (search engine index)

`GET /api/v1/posts/search?q=<words>&page&size&from&to` finds posts by title and content, best match first; `from` and `to` are days in UTC, both included. Matching runs in an OpenSearch index instead of `LIKE` queries on board's database: a projection in a separate store that decides which posts match and in what order, while the posts shown are read from the database. Its events carry ids only (event notification, unlike the author copy in 3-7, whose events carry the data). The database stays the source of truth, and the index follows it. The events, the index layout and the rules are the same as the Rust services'.

1. Every post change (create, edit, delete, an admin's removal) writes a `board.post.changed` event (`postId`) to board's outbox in the same transaction.
2. The indexer, a consumer inside board with its own group (`board-search`) on `board.events`, reads the post's current state from the database and overwrites its document (title and searchable text), or removes it once the post is deleted. Events carry ids only, so a redelivered event writes the current state.
3. The engine returns the ids of the best matches; board then reads those posts, with the author's current nickname and photo, from its database, as the list does. A post deleted since it was indexed is left out (the indexer removes its document; a search changes nothing), so a stale document never shows a deleted post or an old nickname.
4. Searches read the alias `posts`; the indexer writes to `posts-write`. Both start on the index `posts-1`.

```sh
docker compose -f deploy/compose/dev.yml --profile search up -d --wait opensearch   # OpenSearch with nori, about 1 GB of memory
# board, with these in .env (or exported):
#   APP__SEARCH__ENABLED=true  APP__SEARCH__URL=http://localhost:9200  APP__SEARCH__ANALYZER=nori
curl -s "localhost:8080/api/v1/posts/search?q=고양이" | jq '.totalElements, .items[0].title'
```

- **Eventual consistency**: a new or edited post is found by its new words once the relay, the indexer and the engine's refresh (1 second) have passed, normally within a few seconds. Compromise: with several board instances, two changes to the same post handled at once can leave the older text indexed until the next change or a rebuild; the post shown is still the current one. A page can hold fewer items than `size` when stale documents were dropped, and `totalElements` counts matches up to 10,000.
- **Off or down**: with `APP__SEARCH__ENABLED=false` (the default) or when the engine does not answer, search answers `503` and the rest of the board works. The indexer retries a failed event and then moves it to `board.events.dlq`. With RabbitMQ that queue also holds user's dead letters, and "Move messages" back to the `board.events` exchange reaches both groups, so after a long outage rebuild the index instead. With Redis Streams a failed event is delivered up to 5 times, at least 60 seconds apart, and the dead-letter stream keeps about 10,000 entries; nothing moves them back, so rebuild the index after an outage of more than a few minutes. The edge limits search to 60 requests a minute per client (`services.board.routes.search.perMinute` on Kubernetes), does not retry a `503`, and pages stop at the 1,000th result.
- **Circuit breaker**: without it, every search waits the whole `APP__SEARCH__TIMEOUT_MS` (3 seconds) while the engine does not answer. The search calls of requests go through a count-based resilience4j breaker named `search` (`SearchBreaker`, `search.breaker` in `board/src/main/resources/application.yml`, `APP__SEARCH__BREAKER__*`): when half of the last 20 calls failed, once 10 are in, it opens and searches answer `503` with `Retry-After` at once, without calling the engine, for 30 seconds; then 3 calls go through and decide whether it closes or opens again. Timeouts, connection errors, `5xx` and `429` count as failures; other `4xx` do not. There is no retry in the service (the edge does not retry a `503` either), so an outage does not multiply the calls. The indexer and the rebuild bypass the breaker: they have their own retries. The state is the gauge `resilience4j_circuitbreaker_state{name="search",state}` (1 for the current state) and refused calls `resilience4j_circuitbreaker_not_permitted_calls_total{name="search",kind="not_permitted"}` on `/actuator/prometheus`, the names the Rust services export; each change of state is logged. Each instance keeps its own breaker. Only search has one: the other synchronous calls on the request path (object storage, the mail of a local sign-in link, the OAuth providers) are too rare to fill the window before an outage ends. They have their own caps instead: object storage gives up after 10 seconds (3 to connect), and every database connection caps one statement at `APP__DATABASE__STATEMENT_TIMEOUT_MS` (10 seconds, PostgreSQL `statement_timeout`; `0` turns it off).
- **Rebuilding the index**: `java -jar board/build/libs/board-*.jar reindex-search` (Kubernetes: run the board image with the argument `reindex-search`), or, where only the native image runs (fly.io), `POST /internal/v1/posts/reindex-search` on board with `authorization: Bearer $APP__ADMIN__JOB_TOKEN` (answers `{"posts": n}`, as the user operations API in 3-5; a second call while one runs answers `409`, and the rebuild finishes even if the caller disconnects). It creates `posts-<time>`, moves `posts-write` there, copies every post from the database (a document the indexer wrote meanwhile is kept; a post deleted while its batch was copied is removed again), moves `posts` there and deletes the older `posts-<number>` indexes no alias points at. If it fails, writes go back to the current index, and changes made while it ran are not searchable until it runs again: run it again. Run one at a time. Run it after changing the analyzer or the mapping, after the engine lost data or was powered off (Aiven's free plan powers a service off when it sees no activity for a while), or when posts existed before search was turned on. Searches keep working during the rebuild, but match the old index until it ends.
- **Analyzer** (`APP__SEARCH__ANALYZER`): `nori` splits Korean into morphemes (the `analysis-nori` plugin; the compose image installs it, Amazon OpenSearch Service includes it). `icu` splits on word boundaries (the `analysis-icu` plugin) for hosts without nori, such as Aiven's free plan; a compromise: particles stay attached, so `고양이를` does not match `고양이`. `standard` needs no plugin and matches overlapping two-character pieces of Korean text. Changing it needs a rebuild.
- **Hosting**: any OpenSearch 2 or 3, or Elasticsearch 7.10 or later, reached with `https://user:password@host:port`. Amazon OpenSearch Service works with fine-grained access control (a master user, basic auth); IAM request signing would be another adapter behind the same port (`PostSearchPort`). Aiven's free plan: copy the Service URI into `APP__SEARCH__URL` and use `icu`; limits are 4 GB RAM, 20 GB disk, 50 connections and 2 shards, and a service without activity is powered off after a notice mail (power it on in the console, then rebuild).

### 3-9. Post caching (HTTP)

`GET /api/v1/posts`, `GET /api/v1/posts/{id}` and `GET /api/v1/posts/{id}/comments` answer `200` with a weak `ETag` (`W/"<first 16 bytes of the body's SHA-256, base64url>"`) and `Vary: Authorization`; a request whose `If-None-Match` matches (or is `*`) gets `304` without a body (`PostCacheFilter`, the same rules as the Rust services). Anonymous reads are `Cache-Control: public, max-age=30, stale-while-revalidate=30`, so a shared cache may keep them; a member's (with `x-user-id`) are `private, no-cache` and revalidated on every use, so members read their own writes. The body never depends on the caller. `GET /api/v1/me/likes` gets the member's headers too (3-10). An anonymous reader can see a post, comment, nickname or an admin's hide or removal up to 60 seconds late (bounded staleness). Search, admin reads, `HEAD`, errors, writes and answers of unknown size or over 8 MiB carry no caching headers. There is no server-side cache until the load is measured.

### 3-10. Post likes

A member likes a post with `PUT /api/v1/posts/{id}/like` and takes it back with `DELETE`; both answer `204` and repeating one changes nothing. Posts, the list and search results carry `likeCount`; `GET /api/v1/me/likes?postIds=<id>,<id>` (at most 50) answers which of them the member likes, in the order asked, privately (`Cache-Control: private, no-cache`). The API is the same as the Rust services'.

```sh
curl -si -X PUT "localhost:8080/api/v1/posts/$POST/like" -H "Authorization: Bearer $AT" | head -1   # 204
curl -s "localhost:8080/api/v1/me/likes?postIds=$POST" -H "Authorization: Bearer $AT"              # {"postIds":["..."]}
curl -s "localhost:8080/api/v1/posts/$POST" | jq .likeCount
```

- **Storage**: a row per like in `post_likes` (deleted when taken back) and the count in `posts.like_count`, changed in the same transaction by `like_count = like_count + 1` (or `- 1`) only when a row was added (or removed). A like is not a post change: no event, no new `updated_at`, no reindexing. `PostEntity` maps the count read-only, so saving a post never writes it.
- **Busy posts** (hot row): every like of a post updates the same row. A like waits at most 500 ms for that row's lock (`SET LOCAL lock_timeout`), then answers `503` with `Retry-After: 1` and adds 1 to `board_like_lock_timeouts_total` on `/actuator/prometheus`. A `503` without `Retry-After` means the member check (Redis) did not answer. The edge limits likes to 30 a minute per client (`services.board.routes.like.perMinute` on Kubernetes), each Envoy replica on its own.
- **Compromise**: a guest can see a count up to 60 seconds old (3-9).
- **Purged members**: when board receives a member's `deleted` event (3-7), it removes that member's likes and lowers the counts, one post at a time; a redelivered event removes nothing twice. A withdrawn member who can still restore keeps them.

### 3-11. Reports of posts

A member reports someone else's post with `POST /api/v1/posts/{id}/reports`; the answer is `204`, also when the member reported it before. When 3 members (`APP__REPORTS__HIDE_THRESHOLD`) have open reports on a post, it is hidden until an admin decides. The API is the same as the Rust services'.

```sh
curl -si -X POST "localhost:8080/api/v1/posts/$POST/reports" -H "Authorization: Bearer $AT" -H 'content-type: application/json' -d '{"reason":"spam"}' | head -1   # 204
curl -s "localhost:8080/api/v1/admin/posts?reported=true" -H "Authorization: Bearer $ADMIN" | jq '.items[] | {id, hiddenAt, openReports}'
```

- **Reasons**: `spam`, `abuse`, `sexual`, `privacy`, `illegal`, `other`. Admins see how many reports give each reason (`reportReasons` of one post), not who reported.
- **Deciding**: `POST /api/v1/admin/posts/{id}/hide` settles the open reports and keeps the post hidden; `POST /api/v1/admin/posts/{id}/reports/dismiss` settles them and shows the post again if they hid it, but not a post an admin hid meanwhile. Both take a reason, and the audit entry carries the number of reports settled.
- **After a decision**: settled reports no longer count and a member reports a post once, so hiding it again takes new reports from other members, also when the author has edited it since.
- **Limits**: a report takes the post row's lock like a like (3-10), with the same `503` and `Retry-After: 1` on a busy post, but without a counter. The edge allows 10 reports a minute per client.
- **Purged members**: their reports are removed with their likes (3-10); a post they helped to hide stays hidden, found with `status=hidden`. Without open reports left, only `unhide` shows it.

## 4. Images

```sh
scripts/ci/build-images.sh dev user board                 # localhost:5000/matoo-user:dev, matoo-board:dev
REGISTRY=localhost:5000 PUSH=1 scripts/ci/build-images.sh "$(git rev-parse --short HEAD)"
```

`deploy/docker/Dockerfile` has two targets. Local builds use `jvm` (the default): a Spring Boot jar on a distroless JRE, built in a minute or two. `native` (GraalVM) is only for fly.io and is built by the GitHub Actions workflow `fly` (section 5-1); `IMAGE_MODE=native` builds it locally, with about 10.5GB of Docker memory and 10 to 15 minutes per service.

Run them together as containers:

```sh
ENVOY_USER_HOST=user ENVOY_BOARD_HOST=board \
  USER_IMAGE=localhost:5000/matoo-user:dev BOARD_IMAGE=localhost:5000/matoo-board:dev \
  docker compose -f deploy/compose/dev.yml --profile app up -d --wait
scripts/e2e/images.sh localhost:5000/matoo-user:dev localhost:5000/matoo-board:dev 512m   # throwaway stack + smoke test
```

## 5. Kubernetes and fly.io

- minikube: [deploy-k8s.md](deploy-k8s.md). `scripts/k8s/deploy.sh`
- fly.io: [deploy-fly.md](deploy-fly.md), and the steps below

### 5-1. fly.io from a fork

GitHub Actions builds the images, tests them and deploys them, so your own machine needs nothing but a browser.

1. Fork this repository on GitHub. In the fork, open the Actions tab and enable workflows.
2. Create the free services: a fly.io account (`fly tokens create org` gives the deploy token), two Supabase projects (user, board), a Redis Cloud database and a CloudAMQP instance. For post search, also an Aiven OpenSearch service (optional, 3-8).
3. Put `.env.prod.sample` and `deploy/fly/env.sample` together in one text file and fill it in: `FLY_API_TOKEN`, the database, Redis and AMQP URLs, and a `FLY_APP_PREFIX` of your own (fly app names are global).
4. In the fork: Settings > Secrets and variables > Actions > New repository secret. Name `ENV_PROD`, value the whole file (see the note below if it was `ENV_FLY`). With mail on, also add the optional secret `SMOKE_EMAIL` (3-5c).
5. Actions > fly > Run workflow. It takes about 20 minutes (native build, test, deploy).
6. The run summary shows the address, `https://<prefix>-edge.fly.dev`. Check it with `EDGE=https://<prefix>-edge.fly.dev scripts/e2e/smoke.sh`.

Deployed before this file had its name? It was `.env.fly`, and the repository secret was `ENV_FLY`. Rename it (`mv .env.fly .env.prod`), register the new secret (`gh secret set ENV_PROD < .env.prod`), then delete the old one (`gh secret delete ENV_FLY`).

The machines have 256MB: user takes about 4 minutes to start, and board about a minute after it wakes. On a trial account fly stops machines after 5 minutes; add a payment method to keep them running. Stop them when you are done: `fly machine list -a <app>`, then `fly machine stop -a <app> <id>`.

### 5-2. Schema changes that rename tables

Each service migrates its schema with Flyway when it starts, so an image older than the migration fails every query on the new schema. user V9 and board V5 rename tables and columns to the Rust services' names; deploy them like this:

1. Back up both databases (`pg_dump`).
2. Check that no provider account is linked to two members; V9 stops with an error if one is:
   `SELECT provider_key, provider_uid, array_agg(user_id) FROM provider GROUP BY 1, 2 HAVING COUNT(*) > 1;`
3. fly.io: deploy as usual (one machine per app is replaced in place), then wake board with any `/api/v1/posts` request so V5 runs.
4. Kubernetes: scale user and board to 0 (`kubectl scale deploy/user deploy/board --replicas=0`) before the sync, so no old pod runs on the renamed tables.
5. Rolling back means restoring the backup; redeploying the old image does not work.

## 6. Local CI/CD (Jenkins, Argo CD)

Flow: `git push` -> Jenkins (checks, JVM image build and push) -> Argo CD (syncs the Helm chart with the cluster). Native images are for fly.io only (section 5-1).

### 6-1. Jenkins

```sh
docker compose -f deploy/compose/ci.yml up -d --build
docker compose -f deploy/compose/ci.yml exec jenkins cat /var/jenkins_home/secrets/initialAdminPassword
```

Open http://localhost:8090, enter the password above, install the suggested plugins, and create a Pipeline job with "Pipeline script from SCM" and Script Path `deploy/jenkins/Jenkinsfile`.

Docker Desktop's daemon cannot see the Mac's `localhost:5000`. Add `host.docker.internal:5000` to `insecure-registries` under Settings > Docker Engine.

### 6-2. Nexus (optional)

```sh
docker compose -f deploy/compose/ci.yml --profile nexus up -d
```

Check the Maven proxy repository group `maven-public` at http://localhost:8091, then run Jenkins with the build parameter `USE_NEXUS=true`. Gradle switches its repositories to Nexus through `deploy/jenkins/nexus.init.gradle.kts`.

### 6-3. Argo CD

```sh
kubectl create namespace argocd
kubectl apply -n argocd --server-side -f https://raw.githubusercontent.com/argoproj/argo-cd/v3.6.7/manifests/install.yaml
kubectl -n argocd rollout status deploy/argocd-server
kubectl apply -n argocd -f deploy/argocd/application.yaml
```

Expected: `matoo` is `Synced` and `Healthy`. Secrets are not in Git, so create them first with `scripts/k8s/deploy.sh`.

Verification status (2026-12-10): a Jenkins run on `main` passed Verify, Images and Deploy, and Argo CD synced the chart to the commit tag; the E2E smoke test passed afterwards. With JVM images the run took under a minute with a warm Gradle cache, and the Docker VM peaked at 6.2GB with minikube running. The pods use 357 to 421Mi of their 512Mi limit.

## 7. Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| `Could not resolve placeholder` at start | A secret environment variable is missing | Check the keys in the sample files |
| `401` `Jwt verification fails` with a token | Envoy's cached public key differs from user's key | `docker compose -f deploy/compose/dev.yml restart envoy`, or wait 5 minutes (JWKS cache) |
| `503` through the edge | Envoy cannot reach user or board | Check that the services run and that `host.docker.internal` works |
| `404` on an internal path (`/internal/...`) | Intended | Service-to-service calls do not go through Envoy |
| `ClassNotFoundException` or `MissingReflectionRegistrationError` in a native image | Reflection not registered at build time | Add a hint with a `RuntimeHintsRegistrar` and rebuild |
| Native build ends with `Exit code 137` | Not enough build memory | Set memory to 12GB in Docker Desktop > Settings > Resources |
| `authorNickname` stays `null` or old | board's consumer is not running, or the copy was never filled | Check board's log for the listener on `user.events.board-service` (dead letters in `user.events.dlq`); for members from before the copy, run `republish-members` (3-7) |
| Search answers `503` | Search is off, or the engine does not answer (an Aiven free service powers off without activity) | Check `APP__SEARCH__*` of board and the engine; after a long pause or a power-off, rebuild the index (3-8) |
| A post is missing from search | The indexer did not run, or the index lost data | Check board's log for the listener on `board.events.board-search` and dead letters in `board.events.dlq`; rebuild the index (3-8) |
| Flyway `checksum mismatch` | An applied V file was edited | Revert the edit and add a new `V<n>__*.sql` |
| `relation "post" does not exist` or `column "user_id" does not exist` | An image older than user V9 / board V5 runs on the renamed schema | Deploy the current image, or restore the backup (5-2) |

## 8. Adding a service

A service is one entry under `services:` in `deploy/helm/matoo/values.yaml`. The chart makes every Kubernetes resource and edge route from it; no template changes. The comments in that file explain the keys.

```yaml
services:
  shop:
    enabled: true
    image: matoo-shop
    replicas: 2
    port: 8084
    public: true                  # the edge may connect
    routes:
      items: { path: /api/v1/items, public: true }        # no token needed
      orders: { path: /api/v1/orders }                    # members only
      checkout: { path: /api/v1/orders/checkout, match: Exact, method: POST, perMinute: 10 }
    jobs:
      expire-carts: { schedule: "0 4 * * *" }             # runs the image with `expire-carts`
    existingSecret: shop-secrets
    resources:
      requests: { cpu: 50m, memory: 320Mi }
      limits: { memory: 512Mi }
```

Outside the chart, `scripts/ci/check-services.sh` names what is missing:

| File | What to add |
|---|---|
| `<name>/`, `settings.gradle.kts` | The Gradle module ([AGENTS.md](../AGENTS.md)) |
| `<name>/src/main/resources/db/migration/<name>/postgres/` | The Flyway SQL |
| `<name>/contracts/`, `settings.gradle.kts` | Only when the service publishes events: the module `:<name>-contracts` with their names, payloads and sample JSON, like `board/contracts`. Other services depend on this module alone (`scripts/ci/check-core.sh`) |
| `deploy/compose/dev.yml` | The service `<name>` |
| `deploy/compose/initdb/01-init-databases.sql` | The role and the database |
| `deploy/envoy/envoy.yaml.tmpl`, `scripts/envoy/render.sh` | The cluster `<name>` with `@<NAME>_HOST@` and `@<NAME>_PORT@`, and their defaults |
| `deploy/fly/<name>.toml` | The fly app |
| `.github/workflows/fly.yml` | `<name>` in the build matrix |
| `scripts/lib/spring-env.sh` | The function `env_<name>` (`-` becomes `_`) with the service's environment |

COMPROMISE: fly.io and local runs use a static Envoy config, so the routes are written a second time in `deploy/envoy/envoy.yaml.tmpl` (token rule, route and limit). `scripts/envoy/test-limits.sh` sends real requests and fails when the two differ.

Nothing checks these, because each service needs its own values there:

- `scripts/k8s/deploy.sh`: the line that creates `<name>-secrets`, and the database port in `egress_ports`; without it the NetworkPolicy blocks the new service's database.
- `.env.prod.sample` and `deploy/minikube/env.sample`, and your own files made from them: `<NAME>_DATABASE_URL`. A key that the service gets unchanged names it in `@for=<name>`.
- `deploy/compose/dev.yml`: `ENVOY_<NAME>_HOST` of `envoy-config`.
- `scripts/fly/deploy.sh`: the app's block (secrets, deploy, the edge's environment).
- `scripts/e2e/images.sh` and its call in `.github/workflows/fly.yml`: the image argument and its variable, before the memory argument, and the port to wait for.

Then run the checks (Docker and Helm):

```sh
scripts/ci/check-services.sh && scripts/ci/check-edge.sh && scripts/envoy/test-limits.sh
```

Expected: each ends with `all passed`.
