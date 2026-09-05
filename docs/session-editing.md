# Session editing · 0.5.0

## Remove an exercise

During a workout, open the exercise's three-dot menu and choose Remove exercise. Confirm to remove that session entry and its sets. The exercise library and other sessions are unchanged. Finished sessions expose the same action inside edit mode.

## Edit a finished session

Open a session from History and tap the pencil. You can change weight, reps, RIR, completion and warm-up flags, add/delete sets, add/remove exercises, and edit the title and notes.

- Save applies the whole edit atomically, then schedules a cloud snapshot if enabled.
- Back offers Keep editing or Discard edits when there are changes.
- The editor stores every queued change in a separate Room draft. Relaunching resumes it.
- Completed sets must be valid to save. Invalid input stays in the draft; the saved session remains unchanged.
- Keep at least one completed set. To remove the whole session, discard the draft and use session deletion.
- Original dates, duration, and completion state are preserved. Historical edits neither start rest timers nor trigger PR celebrations.
- Another active workout can coexist with the historical draft; its sets and timer are not changed by saving the edit.

Analytics and cloud/file backups use the committed session, not the edit draft. Save first to include corrections in a backup. Historical drafts are local-only and are not transferred to another device through an export.

## Storage and safety

Room schema 3 adds only `session_edit_drafts`, a single-row table containing the original session revision and its working draft. Migrations 1→2→3 and 2→3 preserve existing records. Training backup format stays at version 2.

Save compares the stored original revision against the current session before writing. A conflicting change is rejected, not overwritten. The replacement is scoped to that workout, validates the resulting backup relationships, and rolls back in full on insertion failure. A failed save retains the draft. Restore clears historical drafts in the same transaction as the library replacement; invalid restores clear nothing.

The original `convexSourceJson` remains archival provenance. Newly added entries and sets have new IDs and no inherited provenance.

## Palette and density

The supplied light/dark sage, gold, and rust tokens are mapped to native Material 3 roles. Gold is the record accent and selection tint; rust marks destructive actions. No CSS runtime, Tailwind, or web fonts were added.

Finished set rows are plain numbers rather than disabled forms. A small trophy row replaces the benchmark panel. Previous-session dates appear once per exercise, while each set keeps its own previous values. Full reference details remain in accessibility labels and exercise insights. Stats explanations moved behind How stats work. The start-workout button no longer sits inside a promotional hero card.

## Checks

Run `./scripts/test-android.sh`. Tests use a separate `.uitest.debug` application and synthetic cloud configuration. Repository and UI tests cover removal scope, save/discard, draft recovery with a fresh ViewModel, invalid edits, stale originals, rollback, additions, restore invalidation, migrations, and absence of historical PR/timer side effects.

Verified: 33 JVM tests, 33 emulator tests, 8 Worker tests, and 11 converter tests passed. Debug and minified unsigned release builds succeeded; lint reported no errors. Both palettes and 1.6× system text scaling were inspected. Device appearance settings were restored afterward.

The real development database migrated from schema 2 to 3. All 26 exercises, 28 workouts, 113 entries, and 240 sets matched the pre-update database field for field. The preview-only edit draft was discarded, leaving no pending edits.
