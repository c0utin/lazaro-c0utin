# WorkOS + Turso cloud backup

Cloud backup is optional. Room remains the database on each device, and sign-in never gates local training. This is versioned backup/restore, not multi-device synchronization.

## What's implemented

- WorkOS AuthKit in a Custom Tab, public-client authorization code flow with S256 PKCE, random state, a ten-minute callback window, and single-use callback consumption.
- Refresh tokens and pending PKCE state encrypted with an Android Keystore AES-GCM key and written atomically. Access tokens stay in memory. Refreshes are serialized. Temporary network failures do not discard refresh credentials.
- Explicit association between a local library and a WorkOS account. Signing into another account cannot upload the previous account's library. Restoring a different cloud library requires confirmation and pauses uploads. File restores also pause uploads and require fresh association.
- Manual upload, upload after finishing a workout, and a twelve-hour periodic fallback. WorkManager waits for a connection and sufficient battery, persists work across process restarts, and retries transient failures with exponential backoff.
- An immutable pending upload file with a stable ID, sequence, checksum, and account/library/backend scope. Lost acknowledgements retry the same bytes. A restore or account transition invalidates old queued uploads.
- A Cloudflare Worker that validates WorkOS JWTs and stores snapshots in Turso. Ten snapshots per device, up to five devices per account, a 5 MB limit per snapshot, and an explicit user allowlist.
- Device labels, capture/upload dates, counts, last successful backup time, restore previews, and SHA-256 verification on upload/download.

The app does not contain a WorkOS API key or Turso token. A Worker only needs the public WorkOS client ID/JWKS configuration plus a server-side Turso secret. The original `ownerId` fields in migrated documents have no authority over cloud access.

## Existing WorkOS environment

The local `cloud.properties` uses the mobile client ID from the old Expo configuration. The archived web configuration has a different client ID, and its API key did not resolve the migrated data's owner. Do not mix those environments.

These redirect URIs were registered on 2026-09-05 in the existing Production application, client `client_01KDNJSFTCTMCGVNRK7J70H03N`. For another deployment, register them in the **same WorkOS environment as the mobile client and your user**:

```text
com.lazarus.training.debug.auth://callback
com.lazarus.training.auth://callback
```

The first is the normal development APK; the second is the release APK. Both now pass authorization endpoint probes and redirect to AuthKit's `/bootstrap` page. The old `lazarus://auth/callback` URI was preserved, and `https://lazarus-pi.vercel.app/callback` remains the default.

WorkOS CLI 0.22.0 authenticated successfully, but its environment-level redirect setter returned a GraphQL error. Registration succeeded using the CLI source's authenticated request helper and its catalogued application-specific `setUserlandApplicationRedirectUris` mutation, targeting application `app_01KKFDZ9YDDQAWM21KABPY04P8`. A dry run and subsequent read-back verified all four redirects and the unchanged default. No full user sign-in was performed.

The Worker accepts the configured WorkOS issuer, including the root issuer with or without a trailing slash. For the default WorkOS API issuer it also accepts the existing app's client-scoped native issuer, `https://api.workos.com/user_management/<clientId>`. All use that client's fixed JWKS endpoint. An optional `WORKOS_AUDIENCE` can enforce a custom audience; any audience supplied by a token must match the expected audience even when the setting is omitted.

The user's WorkOS ID comes from the provider dashboard, or from the original snapshot's owner field for configuring this personal server's allowlist. It is a public identifier, not a credential. A wrong-environment user gets HTTP 403 instead of being associated automatically.

## Provision the cloud service

Live deployment requires access to your Cloudflare and Turso accounts. The repository does not contain those credentials and does not provision a paid account automatically.

Install/sign into the CLIs:

```sh
brew install tursodatabase/tap/turso
turso auth login
cd cloud
bun install --frozen-lockfile
bunx wrangler login
cd ..
```

Create a dedicated database, then write public configuration. Replace the placeholders with your existing mobile WorkOS client, your WorkOS user ID, and your Cloudflare Workers subdomain:

```sh
turso db create lazarus-backups
export TURSO_DATABASE_URL="$(turso db show lazarus-backups --url)"

python3 scripts/configure_cloud.py \
  --client-id client_YOUR_MOBILE_CLIENT \
  --allowed-user-id user_YOUR_USER \
  --api-url https://lazarus-cloud-backup.YOUR_SUBDOMAIN.workers.dev \
  --turso-url "$TURSO_DATABASE_URL"
```

The helper writes two ignored files: `cloud.properties` for Android and `cloud/wrangler.deploy.json` for Wrangler. They contain public configuration only. If needed, supply `--account-id` for Cloudflare or `--issuer` for a custom WorkOS auth domain.

Create the database token, initialize the schema, install the Worker secret, and deploy. Do not run these commands with shell tracing enabled:

```sh
export TURSO_AUTH_TOKEN="$(turso db tokens create lazarus-backups)"
(cd cloud && bun run migrate)
printf '%s' "$TURSO_AUTH_TOKEN" | (cd cloud && bunx wrangler secret put TURSO_AUTH_TOKEN --config wrangler.deploy.json)
(cd cloud && bun run deploy)
unset TURSO_AUTH_TOKEN
```

A new Worker may require confirming its creation when setting the first secret. Token expiration and rotation are managed in Turso; replace the Worker secret before the token expires. The schema script creates only missing backup tables and indexes, without dropping data.

Finally, rebuild/install the app:

```sh
./scripts/run-android.sh LazarusApi36
```

`/health` reports the service/protocol only. It is not proof that WorkOS and Turso credentials are working. Verify an authenticated upload and restore before relying on cloud backup.

## Use it

1. Open Backup and sign in.
2. Choose **Enable cloud backup** and confirm the account and local workout count. Nothing uploads before this confirmation.
3. Wait for **Cloud backup saved** and a successful backup timestamp.
4. On the phone, install a build using the same public client/API configuration, sign in to the same account, and choose **Restore from cloud**.
5. Select the correct device snapshot, inspect its counts and date, then confirm replacement. Enable backup again if this phone will be your main device.

An empty emulator backup cannot overwrite a phone snapshot. Histories are separate per device, and restore always requires a selection. Late retries cannot become the latest snapshot after retention because the server retains a per-device sequence high-water mark.

Signing out pauses/cancels local backup work, deletes local credentials, and opens WorkOS's logout endpoint for the current session. It never deletes local workouts or cloud snapshots. Already issued access tokens are subject to WorkOS's expiry semantics; this is not a claim of instantaneous revocation of every copied JWT.

## API

All `/v1/*` routes require a WorkOS bearer access token. No browser cookies or client-provided user IDs authorize access.

| Route | Purpose |
| --- | --- |
| `GET /v1/account` | Confirm the verified account scope before associating local data |
| `GET /v1/backups` | List up to 50 owned snapshots, newest upload first |
| `PUT /v1/backups/:uuid` | Store raw backup JSON with device ID/name/sequence headers |
| `GET /v1/backups/:uuid` | Download owned snapshot bytes plus their checksum |
| `GET /v1/agent-sets?after=:seq` | Up to 500 agent-logged sets after a cursor; see [agent sync](muse-agent.md) |

Uploads are transactional and idempotent. Reusing an ID with different bytes or retrying an obsolete sequence returns 409. A backup owned by another account is indistinguishable from a missing backup. The allowlist prevents an unrestricted public signup endpoint from creating database costs.

## Privacy and limitations

- HTTPS in transit and account-scoped access. Backups are **not end-to-end encrypted**; the service operator can read their contents.
- Refresh credentials and pending authorization state never enter training exports, snapshots, logs, or the Worker database.
- The Worker contains no payload/token logging and disables its configured observability. Providers still operate their own authentication, infrastructure, and billing systems.
- Android schedules background work; upload timing is not exact, and force-stopped apps do not run until Android permits them to resume.
- No automatic merging, cloud deletion UI, or account deletion flow yet. Device cleanup is an administrator operation. Keep manual exports too.
- A build without a configured HTTPS Worker URL remains fully usable offline and shows cloud setup as incomplete.

## Verify safely

```sh
python3 -m unittest discover -s scripts/tests -v
(cd cloud && bun run check && bun run test && bun run bundle && bun audit)
./scripts/test-android.sh
```

The Android test script uses fake network configuration and installs `com.lazarus.training.uitest.debug`. Its WorkOS/Worker requests are intercepted in tests, not sent to live services. Tests never reset the normal `com.lazarus.training.debug` database. Run the normal build script afterward to produce an APK with your real public configuration.

Tests cover PKCE, callback replay/state/expiry, encrypted storage and tamper detection, refresh-token rotation, transient auth errors, stable retries after a lost acknowledgement, account switching, file/cloud restore boundaries, JWT verification, cross-account API access, retention, stale retries, validation, and the existing local workout/database migration flows.
