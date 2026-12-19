# Lazarus Android

This repository is a native Android app. Use Kotlin, Jetpack Compose, Material 3, and Room. Do not reintroduce React Native, Expo, a WebView, a web build, or a backend for the workout flow.

## Data safety

- Room is the source of truth. All core reads and writes must work offline.
- Persist input drafts. Never report a write as saved until its database operation succeeds.
- Keep related writes transactional. Preserve the single-active-workout invariant.
- Never use destructive Room migrations. Commit exported schemas and test explicit migrations when changing a released schema.
- Restore must validate a backup before deleting anything and replace data in one transaction. Do not merge backups silently.
- Workouts never depend on network or authentication. Optional cloud backup uses WorkOS public-client PKCE, a Cloudflare Worker, and Turso. Optional agent sync (`cloud/TursoSync.kt`, `agent/lazarus-agent.ts`) talks to the user's own Turso database directly, with no server; see docs/muse-agent.md. No usage telemetry. Training analytics are calculated locally from Room.
- WorkOS API keys and Turso tokens never belong in an APK, training export, or log. A Turso token the user enters for agent sync is stored only with Android Keystore encryption. Encrypt refresh tokens and pending PKCE state with Android Keystore. Serialize refresh rotation.
- Require explicit library/account association before upload. Account switching, sign-out, and restore must invalidate queued uploads. Imported owner IDs do not authorize cloud access.
- Historical edits use a durable Room draft. Apply only after explicit Save, validating the entire replacement and checking that the original session has not changed. Never reopen a finished workout, start its timer, or emit PR feedback for a historical correction. Restore must clear edit drafts transactionally.
- File exports and cloud snapshots contain private training data; cloud snapshots are not end-to-end encrypted. Never upload a user's library during a test without explicit consent.
- Never clear an installed app's storage without checking that it is a disposable test installation. Run scripts/test-android.sh; UI tests require the separate .uitest.debug package and synthetic cloud configuration.

## Development

Use JDK 17 and `./gradlew`, not the system Gradle installation. Keep local SDK paths, credentials, APKs, generated build output, and signing keys out of version control. The debug package has a `.debug` suffix to isolate it from release data.

Run `./scripts/test-android.sh` and, inside `cloud/`, `bun run check`, `bun run test`, `bun run bundle`, and `bun audit` after relevant changes. Test persistence after force-stop and backup/restore through the real Android file picker when changing those paths.

Prefer standard Material components, 48 dp touch targets, native keyboard behavior, accessible labels, and system dark mode. Keep set entry fast. Avoid decorative motion during repeated workout actions.
