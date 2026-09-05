# Session clock and set swipes · 0.6.0

The active workout footer now shows elapsed session time, in minutes and seconds, with hours when needed. It derives time from the persisted `startedAt` timestamp. Closing the app or locking the screen does not pause it. The display refreshes once per second while visible; it does not run a background service or write clock ticks to Room. Changing the device clock can affect elapsed time.

Rest countdown controls and automatic rest starts have been removed. The legacy `restEndsAt` field stays in the database and backup format for lossless compatibility. No schema migration or cloud deployment is needed.

Swipe a set left to delete that row. A rust background and trash icon appear behind it. Short drags return to their starting position; right swipes do not delete. The set-number chevron opens the existing menu for tap and keyboard access, and a custom accessibility action offers deletion without swiping.

Active deletions offer Undo with the original values and ID. Historical swipes are available only in edit mode and change the draft, not the saved session. Save or Discard still governs that edit.

Deletion is dispatched once after the gesture settles, not from the gesture's repeatedly evaluated target callback. Gesture state is not saved across recreation. Room owns row removal; a surviving row returns to its position so a failed write does not leave it hidden.

Verification covers elapsed formatting, fresh-ViewModel recovery, ticking, swipe/Undo, short and wrong-direction gestures, historical draft isolation, and retrying a row whose deletion did not commit. Synthetic fixtures use the separate `.uitest.debug` application.

Verified 35 JVM, 38 emulator, 8 Worker, and 11 converter tests. Lint and debug/minified unsigned release builds passed. The real development library matched its pre-update snapshot field for field: 26 exercises, 28 workouts, 113 entries, and 240 sets, with no pending historical draft. Visual swipe and live-clock checks used synthetic data.
