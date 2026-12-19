# Lazarus

A native, local-first Android training log. Kotlin, Jetpack Compose, Material 3, and Room/SQLite. No web runtime or usage telemetry. Local training needs no account or backend; optional cloud backups use WorkOS, a Cloudflare Worker, and Turso.

## Features

- Start and resume a workout. One active workout at a time.
- A bundled library of 26 exercises, offline search, and custom exercises with several target muscles at 1× (primary) or ½× (secondary).
- Log kg, reps, optional reps in reserve, and warm-up sets. Use 0 kg for bodyweight exercises.
- Every field edit goes into Room, including unfinished input. Complete a set only after its values pass validation.
- Live session clock, derived from the saved workout start. It keeps elapsed time across app restarts and screen locking.
- Swipe a set left to delete it, or tap its number for the menu. Active-session deletions offer Undo; historical deletions stay in the edit draft until Save.
- Previous working sets prefill the next workout. Completed workout history and volume exclude unchecked sets and warm-ups as appropriate.
- Delete a set with Undo. Discarding a workout or deleting a completed session requires confirmation.
- Remove exercises from an active session, with confirmation. The exercise library is untouched.
- Edit completed sessions without reopening them: sets, warm-ups, exercise lists, title, and notes. Edits persist in a Room draft until Save or Discard. See [session editing](docs/session-editing.md).
- In-app PR banners and haptics, per-set previous-session comparisons, and an all-time benchmark on each workout exercise.
- An overview of how often and how much each muscle was trained, by day or week, for the last 7, 14, 30, or 90 days or any date range. A Progress tab shows week-by-week strength per exercise, filterable by period and muscle. Exercise detail pages show estimated 1RM trends, best sets by reps, and session history. All calculations run locally. See [analytics rules](docs/training-analytics.md).
- Manual, versioned JSON backup and restore through Android's Storage Access Framework. Reads backup versions 1 and 2; new exports use version 2.
- Local Convex snapshot converter, preserved muscle contributions, weighted muscle volume, and imported workout notes. See [migration instructions](docs/convex-migration.md).
- Optional WorkOS sign-in and private cloud snapshots, with account association, background retries, per-device history, and verified restore. See [cloud setup](docs/cloud-backup.md).
- Optional personal agent sync with your own Turso database, with no server to deploy. A personal agent such as Muse logs sets by voice with the headless `agent/lazarus-agent.ts`, and the phone imports them as finished "Muse" workouts. The agent reads today, the last session, and PRs from the phone's synced snapshots. See [agent sync](docs/muse-agent.md).
- Material 3 with a sage, gold, and rust palette, compact numeric rows, system light/dark mode, native keyboard/focus, and completion haptics.

Manual file backups can go to Google Drive if its document provider is installed. Configured cloud backup uploads after completed workouts and periodically, but only after explicit account association. Neither option merges devices. File backups are unencrypted, and cloud snapshots are not end-to-end encrypted. Keep a copy outside the phone before uninstalling or clearing app storage.

## Install on your agent (one prompt)

Your personal agent (Muse, Claude Code, Amp, or any agent with a shell) logs your sets and answers questions about your training. It installs only the headless `lazarus-agent` tool and a local MCP server: no app, no UI, no web server. Your Turso database is the only thing online.

1. On the phone, open **Backup > Agent sync** and connect your Turso database URL and token.
2. Paste this into your agent, with your URL, token and timezone filled in:

```text
Install the Lazarus training agent on this machine. It is a prebuilt headless CLI plus a local MCP server over stdio. Do not build the Android app or any UI, and do not install Bun or Node.

1. Run this as one command. It downloads the build for this machine (Linux or macOS, x64 or arm64), installs it and saves my settings:
   `OS=$(uname -s | tr A-Z a-z); case $(uname -m) in x86_64|amd64) ARCH=x64;; *) ARCH=arm64;; esac; curl -fsSL "https://github.com/c0utin/lazarus-muse/releases/latest/download/lazarus-agent-$OS-$ARCH.tar.gz" | tar -xz -C /tmp && LAZARUS_TURSO_URL="libsql://YOUR-DB.turso.io" LAZARUS_TURSO_TOKEN="YOUR-TOKEN" TZ="America/Sao_Paulo" "/tmp/lazarus-agent-$OS-$ARCH/install.sh"; rm -rf "/tmp/lazarus-agent-$OS-$ARCH"`
   It must print a line starting with {"ok":true. If not, show me the error.
2. Register the local MCP server it prints, named "lazarus" (command: the installed lazarus-agent, args: ["mcp"]), in your MCP settings. If you can't use MCP, use the `lazarus-agent` CLI from your shell instead.
3. If you support skills, copy ~/.lazarus-agent/skills/lazarus into your skills folder so the lazarus skill loads whenever I talk about training.
4. Read the guide (the lazarus_guide tool, or `lazarus-agent guide`) and follow it whenever I talk about training: log sets I tell you or send as photos, and answer from today, last and pr.
5. Reply in one line that you're ready, with how many exercises you can see.
```

The tarball holds one standalone executable, so the machine needs only `curl` and `tar`. The installer copies it to `~/.local/bin/lazarus-agent` and saves your settings to `~/.lazarus-agent/env`, which only you can read. Afterwards, say things like "bench 85 for 6, two sets" or "what's my squat PR?". Details: [agent sync](docs/muse-agent.md).

## Run on macOS

Requirements: JDK 17, Android SDK platform 36, SDK build tools, platform-tools, and an Android emulator or phone. Android Studio's SDK Manager can install these. Use an ARM64 system image on Apple Silicon. The Gradle wrapper downloads the pinned Gradle version and verifies its distribution checksum.

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
export ANDROID_HOME="$HOME/Library/Android/sdk"
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"

# Uses an existing emulator or starts this AVD; never wipes its data.
./scripts/run-android.sh LazarusApi36
```

Or open the repository root in Android Studio, select a compatible Gradle JDK, let Gradle sync, and Run `app`.

For a connected device:

```sh
./gradlew assembleDebug
adb -s <device-serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <device-serial> shell am start -n com.lazarus.training.debug/com.lazarus.training.MainActivity
```

The debug application ID is `com.lazarus.training.debug`; release uses `com.lazarus.training`. They have separate local data. `local.properties` is ignored. Configure `sdk.dir` there if you don't set `ANDROID_HOME`.

## Verify

```sh
python3 -m unittest discover -s scripts/tests -v
(cd cloud && bun install --frozen-lockfile && bun run check && bun run test && bun run bundle && bun audit)
./scripts/test-android.sh
./gradlew assembleRelease
```

The Android test script installs a separate `com.lazarus.training.uitest.debug` app with synthetic cloud configuration. It never resets your normal development or release database. Cloud network calls are intercepted in integration tests. Run the normal build script afterward to produce an APK using your real public configuration.

Coverage includes numeric validation, Epley calculations, volume, backup round-tripping, malformed/oversized/unsupported backups, invalid references, durable drafts and timers after database reopening, starter data initialization, restore replacement, transaction rollback on an injected insertion failure, and a Compose workout flow with activity recreation.

Release builds are minified and unsigned. Configure your own signing key before distributing a release APK or Play Store bundle. Never commit signing keys or credentials.

## Structure

```text
app/src/main/java/com/lazarus/training/
  cloud/                WorkOS, encrypted credentials, cloud API, WorkManager
  data/                 Room entities, DAO, repository, backup codec, training rules
  ui/                   Compose screens, theme, ViewModel
  LazarusApplication.kt Small manual dependency setup
  MainActivity.kt       Native activity entry point
app/schemas/            Versioned Room schema; commit changes with migrations
app/src/test/           JVM tests
app/src/androidTest/    Database and Compose emulator tests
cloud/                 Authenticated Worker, Turso schema, and server tests
scripts/run-android.sh  Build, install, and launch
scripts/test-android.sh Isolated emulator tests
```

UI reads consistent snapshots from Room. A single ViewModel command queue orders field edits, completion, export, and restore. Repository transactions enforce the workout invariants. There is no optimistic server state or row synchronization. Cloud snapshots have their own durable retry file and background work, separate from local edits.

Backups contain a required format identifier and version, creation time, exercises, workouts, workout exercises, and sets. Version 2 adds muscle contributions, creation/update dates, workout notes, and optional original Convex documents. `convexSourceJson` is archival provenance from migration time; live fields remain authoritative after edits. Room schema 3 adds durable session-edit drafts, with explicit, tested migrations from schemas 1 and 2. Reads are capped at 20 MB. Restore validates IDs, relationships, dates, counts, and completed set values before replacing all training records in one database transaction. It does not merge records. Internal first-run metadata and unapplied historical edit drafts are not part of the export. Save edits before backing up.

## Scope and limitations

- Android 8.0+; kg and reps only. No routines, pounds, or exercise photos yet. Historical editing preserves the original session dates and duration.
- Session time uses the device clock and continues while the app is closed. Changing the device clock can affect elapsed time. Legacy rest deadlines remain readable in backups but are no longer used.
- Optional cloud backup requires a deployed/configured Worker, Turso credentials on the Worker, and registered WorkOS callbacks. It is not live merely because the app builds. Android's automatic OS backup and device transfer remain disabled.
- Cloud snapshots are limited to 5 MB, ten per device, and five devices per account. Manual file backups support 20 MB.
- Convert Convex ZIP snapshots with `scripts/migrate_convex.py` before importing. The converter refuses snapshots with exercise pictures or unsupported nonempty tables rather than silently dropping them.
- The old Svelte/Convex/Expo code remains in JJ history. This rewrite does not delete or migrate any deployed service or production data.

## Manual acceptance checks

1. Turn on airplane mode, cold-launch, start a workout, and add an exercise.
2. Enter weight/reps, complete a set, add another set, and leave a partially entered value.
3. Wait for "Saved on this device", force-stop the debug app, then reopen it. Resume the workout and verify the fields and timer.
4. Finish the workout. Start another with the same exercise and verify prefilled working sets.
5. Export to Downloads. Make another workout, then select the export under Backup. Cancel once and verify nothing changes; select it again and confirm replacement.
6. Try a malformed or unsupported backup. Existing records must remain unchanged.
7. Test the keyboard, system Back, dark mode, and enlarged font settings on a physical phone before release.
