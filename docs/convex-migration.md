# Migrating from Convex

The converter reads a local snapshot ZIP. It does not connect to Convex, change a deployment, or upload your data. Keep the original ZIP.

## Convert

Requires Python 3. No packages to install.

```sh
python3 scripts/migrate_convex.py ~/Downloads/snapshot_your-deployment.zip \
  --output ~/Downloads/lazarus-convex.json
```

The command creates a native version 2 backup and a sibling `lazarus-convex.report.json`. Both files use owner-only permissions and existing files are never overwritten. Store them outside this repository. The report includes counts, warnings, snapshot/backup SHA-256 hashes, completion counts, per-workout volume, and weighted muscle totals.

A snapshot with multiple owners needs an explicit `--owner-id`. Ownership selection happens before reference validation. The converter will not combine different users' workouts or silently adopt unowned records.

## Mapping

| Convex table | Native records |
| --- | --- |
| `exercises` | Exercises, including all muscle contribution IDs, priorities, and multipliers |
| `sessions` | Workouts, including start/completion dates, titles, and notes |
| `sessionExercises` | Workout exercise entries, preserving IDs, order, and creation dates |
| `sessionSets` | Sets, joined to entries by session ID and exercise ID |

Set IDs, numeric kg/reps/RIR, warm-up flags, completion flags, and creation dates are preserved. Integral Convex numbers such as `10.0` become the native text `10`. Missing optional RIR becomes an empty field. The old application's missing-`completed` convention is preserved as `true`; an explicit `false` remains unchecked. Completed sets with invalid values stop conversion instead of being repaired implicitly.

Each imported record also retains its entire original document in `convexSourceJson`, including `_creationTime`, owner/client metadata, and any unrecognized fields. This is a record of the import, not a second source of live state. Editing a set changes its native fields. Copying its values into a new workout does not copy its old provenance.

The `muscle` field is a summary label. `muscleGroups` preserves every original contribution and drives weighted volume. Secondary contributions appear with `½` in exercise labels. Existing version 1 native exercises still work as a single primary muscle.

The converter stops on duplicate IDs, missing references, ambiguous exercise pairs, multiple unfinished workouts, invalid values, oversized data, picture references, or unsupported nonempty tables. Unknown fields on a supported record remain in the original document and are reported. Tied exercise positions are preserved and reported; the native display uses creation date and ID to break ties. No session is automatically marked complete.

## Import on Android

1. Install the updated app. Room migrates existing version 1 databases without deleting workouts.
2. Export any native workouts you want to keep. **Restore replaces all local training data; it does not merge.**
3. Transfer the converted JSON to your phone. For the development emulator:

   ```sh
   adb -s emulator-5554 push ~/Downloads/lazarus-convex.json /sdcard/Download/lazarus-convex.json
   ```

4. Open **Backup → Choose backup**, select the JSON, inspect the counts, then confirm **Replace and restore**.
5. Check history and the active workout. Import does not change the source Convex deployment.

The installed debug app and a signed release app have different application IDs and separate databases. Restore the backup in whichever installation you will actually use.

## Verify the actual database round-trip

Export another backup from the native app immediately after restoration, before editing anything. Copy that file back to your Mac, then run:

```sh
python3 scripts/migrate_convex.py ~/Downloads/snapshot_your-deployment.zip \
  --verify-restored ~/Downloads/native-reexport.json
```

This checks every record and field, every original source document, relationship mapping, and all derived statistics against the converted snapshot. Record ordering and the new backup creation time do not affect the comparison. It writes nothing. A subsequent intentional workout edit will correctly cause this strict migration check to fail.

## Tests

```sh
python3 -m unittest discover -s scripts/tests -v
./scripts/test-android.sh
```

Tests use synthetic records, not private snapshots. They cover conversion, validation, explicit owner selection, legacy completion semantics, metadata preservation, private output permissions, no overwrite, backup version compatibility, Room 1→2 migration, and imported records surviving database export. The Android test script uses the separate .uitest.debug application, leaving the normal development app's imported data untouched.

Room/SQLite remains the native database. Optional cloud snapshots use WorkOS, a Worker, and Turso; the converter itself never connects to those services. There is no multi-device synchronization.
