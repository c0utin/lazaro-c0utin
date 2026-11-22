# Training analytics and records

Version 0.4.0 added local training analytics without changing the Room schema or backup format. Version 0.5.0 adds [historical edit drafts](session-editing.md); analytics still use only committed sessions. No tracking SDK, new service, or network request is involved in calculating these statistics.

## Records during a workout

Checking a valid working set compares it with the exercise's completed-session history and already checked working sets in the current workout. A strict improvement can produce:

- Estimated 1RM PR, using the existing Epley formula.
- Heaviest weight PR.
- Heaviest weight at an already recorded rep count.
- Bodyweight rep PR for sets logged at 0 kg.

The first observation establishes a baseline rather than claiming an improvement. Ties, warm-ups, unchecked sets, and invalid inputs do not earn records. The banner appears only after the set commits to Room. It includes the exercise, weight, reps, and record types, with a haptic cue. It dismisses after eight seconds or by tapping Nice. This is in-app feedback, not an Android notification-shade alert.

The ViewModel remembers the last 100 notified set/value combinations through activity recreation to avoid celebrating an immediate uncheck/recheck twice. Records are derived from the current library rather than stored as permanent awards. Deletion and restore therefore update benchmarks and charts automatically.

Estimated 1RM is an estimate, not a tested maximum. High-rep estimates are less reliable. Bodyweight is not included in recorded load, so bodyweight-only sets have zero estimated 1RM and volume; compare their reps instead.

## Set comparisons and exercise benchmarks

Every set row has its own previous result, including weight, reps, optional RIR, and session date. The reference is the latest finished session before this workout that contains a valid completed set for this exercise.

Working-set ordinals and warm-up ordinals are matched separately. Missing or unchecked previous rows display a dash instead of shifting later results up. Prefilling also preserves these gaps as blank rows. Later sessions never appear as the previous result when viewing an older workout.

The compact trophy reference uses the highest estimated 1RM from finished sessions, with load and reps as tie-breakers. An active workout does not move that comparison target until it finishes. Tap the exercise name or chevron to open its insights. Version 0.5.0 moves the previous-session date into the exercise header and removes repeated explanations from set rows.

## Overview and exercise pages

- The Overview and Progress tabs share a period filter: presets ending today, or any custom date range. Overview defaults to the last 7 days; Progress defaults to 12 weeks.
- Session dates use the device's local time zone. Today is included.
- Volume is the sum of kg × reps for valid completed working sets in finished sessions.
- Muscle frequency lists every muscle trained up to the end of the period, with weighted working sets (primary 1, secondary ½) per day. Periods up to 31 days show one cell per day. Longer periods show one cell per week, or per several weeks so a row never exceeds 14 cells, counted back from the period's end. Periods over 7 days also show sets per week. Last is the number of days since the muscle was trained, counted from the end of the period, including sessions before it. Sort by most sets or longest rest. The app sets no targets.
- Progress lists every exercise trained in the period, most recently trained first, filterable by muscle. Each point is the best working set of a Monday-start week: highest estimated 1RM, or most reps when every set was at 0 kg. Loaded exercises ignore 0 kg sets. Change compares the first and last trained weeks. Expanding an exercise shows the weekly chart and a table of best set, sets, and change from the previous trained week.
- Exercise pages show all-time estimated 1RM, heaviest load, working-set count, last trained date, each session's best estimated 1RM, best weight by rep count, and session history.
- Chart points can be inspected by tapping or using TalkBack's Previous point / Next point actions. Single-point and empty histories are supported. Metric cards switch to a single column at large font scales.

## Deleting a session

Open a finished session from History and tap the trash icon. The confirmation identifies the session and explains that deletion is permanent on this device. The repository transaction deletes only that workout and its dependent entries/sets, retaining the exercise library and other sessions. Active workouts still use the separate Discard action.

A new cloud backup is scheduled if cloud backup is enabled. Older cloud snapshots and exported files are not deleted; restoring one can bring the session back.

## Verification

Tests cover strict record improvements and ties, baseline handling, bodyweight reps, warm-up/draft exclusion, exercise isolation, current-workout comparisons, previous-set gaps and temporal ordering, local dates, empty months, cascade deletion across database reopening, and UI flows for insights, PR feedback, and delete confirmation.

Verified on the API 36 ARM64 emulator: 33 JVM tests and 19 instrumentation tests pass. The existing 8 Worker and 11 converter tests also pass. Debug and minified unsigned release builds succeed. Dark mode and 1.6× system font scaling were inspected on-device; emulator settings were restored afterward.

The real development app's 26 exercises, 28 workouts, 113 entries, and 240 sets were compared before and after installation, field for field, with no changes. Its SLDL page matches the legacy reference: 202.7 kg estimated 1RM, a 160 kg × 8 benchmark, and 8 working sets.

Run `./scripts/test-android.sh`. It uses a separate `.uitest.debug` app and intercepted cloud requests, not your real training library.
