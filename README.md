# Lazarus

A native, local-first Android training log. Kotlin, Jetpack Compose, Material 3, and Room/SQLite. No web runtime, account, analytics, backend, or network permission.

## MVP

- Start and resume a workout. One active workout at a time.
- A bundled library of 26 exercises, offline search, and custom exercises.
- Log kg, reps, optional reps in reserve, and warm-up sets. Use 0 kg for bodyweight exercises.
- Every field edit goes into Room, including unfinished input. Complete a set only after its values pass validation.
- Start a 90-second rest on completion. Add 30 seconds, skip, or restart. The stored deadline survives app restarts.
- Previous working sets prefill the next workout. Completed workout history and volume exclude unchecked sets and warm-ups as appropriate.
- Delete a set with Undo. Discarding a workout requires confirmation.
- Manual, versioned JSON backup and restore through Android's Storage Access Framework. Reads backup versions 1 and 2; new exports use version 2.
- Local Convex snapshot converter, preserved muscle contributions, weighted muscle volume, and imported workout notes. See [migration instructions](docs/convex-migration.md).
- System light/dark mode, Material You dynamic colors on Android 12+, native keyboard/focus, and completion haptics.

Backups can go to Google Drive **if its document provider is installed**. The app writes a document; the provider handles uploading it. There is no automatic backup or synchronization. Backup files are not encrypted. Keep a copy outside the phone before uninstalling or clearing app storage.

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
./gradlew testDebugUnitTest lintDebug
./gradlew connectedDebugAndroidTest
./gradlew assembleRelease
```

**The UI instrumentation test replaces the debug app's training data with its fixture.** Run it on a test emulator, not a debug installation containing workouts you want to keep. Repository tests use separate temporary database files. No test touches the release app's database.

Coverage includes numeric validation, Epley calculations, volume, backup round-tripping, malformed/oversized/unsupported backups, invalid references, durable drafts and timers after database reopening, starter data initialization, restore replacement, transaction rollback on an injected insertion failure, and a Compose workout flow with activity recreation.

Release builds are minified and unsigned. Configure your own signing key before distributing a release APK or Play Store bundle. Never commit signing keys or credentials.

## Structure

```text
app/src/main/java/com/lazarus/training/
  data/                 Room entities, DAO, repository, backup codec, training rules
  ui/                   Compose screens, theme, ViewModel
  LazarusApplication.kt Small manual dependency setup
  MainActivity.kt       Native activity entry point
app/schemas/            Versioned Room schema; commit changes with migrations
app/src/test/           JVM tests
app/src/androidTest/    Database and Compose emulator tests
scripts/run-android.sh  Build, install, and launch
```

UI reads consistent snapshots from Room. A single ViewModel command queue orders field edits, completion, export, and restore. Repository transactions enforce the workout invariants. There is no optimistic server state and no sync queue.

Backups contain a required format identifier and version, creation time, exercises, workouts, workout exercises, and sets. Version 2 adds muscle contributions, creation/update dates, workout notes, and optional original Convex documents. `convexSourceJson` is archival provenance from migration time; live fields remain authoritative after edits. Room schema 2 has an explicit, tested migration from schema 1. Reads are capped at 20 MB. Restore validates IDs, relationships, dates, counts, and completed set values before replacing all training records in one database transaction. It does not merge records. Internal first-run metadata is not part of the export.

## Scope and limitations

- Android 8.0+; kg and reps only. No routines, pounds, charts, exercise photos, or historical workout editing yet.
- Rest timers show the correct remaining time when reopened but do not deliver background notifications or alarms. Changing the device clock can affect them.
- No automatic cloud backup. Android's automatic app backup and device transfer are explicitly disabled; use Export backup.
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
