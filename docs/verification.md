# MVP verification

This records the original local-only MVP checks. For the current optional cloud backup implementation and its separate test setup, see [cloud backup](cloud-backup.md).

Test environment: Apple Silicon macOS, JDK 17, Android 16 / API 36 ARM64 emulator `LazarusApi36`, Pixel 8 profile.

## Automated

- `./gradlew assembleDebug testDebugUnitTest connectedDebugAndroidTest lintDebug assembleRelease`
- 12 JVM tests and 7 emulator tests passed.
- Android lint has no errors. Remaining warnings report newer dependency versions; this project pins a tested compatible toolchain.
- The minified release APK builds unsigned. The debug APK installs and launches in the emulator.
- Inspected APK permissions: no internet, broad storage, or notification permission.

The repository tests exercise database reopening, preserved input drafts and timer deadlines, one active workout, prefilled previous sets, delete/undo ordering, invalid set rejection, read-only finished workouts, replacement restore, rejected invalid restore, and full rollback after an injected SQLite insertion failure. An intentionally empty restore remains empty after reinitialization.

The Compose test starts a workout, searches for bench press, logs 60 kg for 10 reps, completes the set, recreates the activity, resumes the workout, finishes it, and checks the history volume.

## Manual emulator checks

- Enabled airplane mode and started a workout without a connection.
- Completed 60 kg × 10 and added a second set with an unfinished `60.` weight draft.
- Waited for the local saved indicator, force-stopped the process, cold-launched, and resumed. Both sets, completion state, draft text, and the remaining rest time survived.
- Exported through the actual Android document picker to Downloads. Inspected the JSON: format/version headers, 26 exercises, one workout, one workout exercise, and both sets matched the app.
- Discarded that disposable workout, chose the backup, canceled replacement, and verified the database remained empty of workouts.
- Chose the backup again and confirmed replacement. The workout and both sets returned.
- Selected an unsupported-format-version file through the picker. The app reported an error without replacing the existing workout.
- Inspected light mode, dark mode, and 1.3× font scaling. Increased completed-field text contrast after review.

The emulator's Gboard stylus tutorial initially intercepted injected text input. Disabled emulator stylus handwriting for keyboard-based testing. This is a device setting, not an application dependency.

## Not claimed

No physical-phone testing, Play Store release, production data migration, Google Drive provider upload verification, background rest notifications, or automatic backup. The MVP intentionally provides manual backup/restore only.
