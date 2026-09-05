# Cloud backup verification

Version 0.3.0 was built and installed on the API 36 ARM64 emulator.

## Passed locally

- 22 JVM tests.
- 15 Android instrumentation tests, using the separate `.uitest.debug` application.
- 8 Worker tests with real SQLite/libSQL queries and cryptographically signed test JWTs.
- 11 Convex converter tests.
- Worker TypeScript checks, Wrangler bundle dry-run, and dependency audit with no reported vulnerabilities.
- Debug and minified unsigned release builds.
- Compared the real development app's training database before and after installation: all 26 exercises, 28 workouts, 113 workout exercise entries, and 240 sets were unchanged, field for field.
- Confirmed the installed app uses the existing mobile WorkOS client ID, has no configured cloud API URL yet, and shows cloud setup as incomplete while keeping local/file features available.

Android cloud integration tests intercept HTTP requests. They exercise account association, callback replay, lost acknowledgements and exact-byte retries, token rotation, cross-account blocking, restore boundaries, and restoring local data when cloud credentials are corrupt. They do not impersonate a real WorkOS user or upload private workouts.

## Live setup still required

- WorkOS callback registration completed on 2026-09-05 in the existing Production application. Both new Android callbacks now redirect to AuthKit `/bootstrap`. Read-back confirmed the legacy callback and default web callback were preserved. This verifies callback acceptance, not a completed user sign-in.
- Cloudflare and Turso account credentials were not available. No live Worker or Turso database was provisioned.
- No real WorkOS sign-in, cloud upload, or phone cloud restore is claimed as tested.

Follow [cloud-backup.md](cloud-backup.md) to configure the dedicated database and Worker secret, deploy, rebuild, then perform an authenticated upload and restore. Keep manual exports until that live round-trip has been verified.
