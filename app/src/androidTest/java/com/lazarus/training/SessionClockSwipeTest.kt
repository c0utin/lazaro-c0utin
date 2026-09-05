package com.lazarus.training

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.lazarus.training.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class SessionClockSwipeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val repository get() = (compose.activity.application as LazarusApplication).repository
    private var start = 0L

    @Before fun fixture() = runBlocking {
        check(compose.activity.packageName.endsWith(".uitest.debug"))
        start = System.currentTimeMillis() - 720_000
        repository.restore(Backup(exercises = listOf(Exercise("e", "Bench", "Chest")),
            workouts = listOf(Workout("w", "Workout", start, restEndsAt = System.currentTimeMillis() + 90_000)),
            entries = listOf(WorkoutExercise("entry", "w", "e", 0)),
            sets = listOf(WorkoutSet("done", "entry", 0, "60", "10", completed = true), WorkoutSet("extra", "entry", 1))))
    }
    private fun open() {
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Resume workout").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Resume workout").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("swipe-set-extra").fetchSemanticsNodes().isNotEmpty() }
    }
    private fun deleteExtra() { compose.onNodeWithTag("swipe-set-extra").performTouchInput { swipe(Offset(width * .95f, height / 2f), Offset(width * .05f, height / 2f), 400) } }
    private fun clock(): String = compose.onNodeWithContentDescription("Session elapsed time:", substring = true)
        .fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()

    @Test fun leftSwipeDeletesOnlyOneSetAndUndoRestoresIt() {
        open()
        deleteExtra()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("swipe-set-extra").fetchSemanticsNodes().isEmpty() }
        runBlocking { assertEquals(listOf("done"), repository.snapshot().sets.map { it.id }) }
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("swipe-set-extra").fetchSemanticsNodes().isNotEmpty() }
        runBlocking { assertEquals(2, repository.snapshot().sets.size); assertEquals(start, repository.snapshot().active!!.startedAt) }
    }
    @Test fun shortDragAndRightSwipeDoNotDelete() {
        open()
        compose.onNodeWithTag("swipe-set-extra").performTouchInput {
            swipe(Offset(width * .95f, height / 2f), Offset(width * .75f, height / 2f), 800)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("swipe-set-extra").performTouchInput { swipeRight() }
        compose.waitForIdle()
        runBlocking { assertEquals(2, repository.snapshot().sets.size) }
        // A cancelled gesture must not leave the row stuck or disable the next swipe.
        deleteExtra()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("swipe-set-extra").fetchSemanticsNodes().isEmpty() }
    }
    @Test fun elapsedClockTicksAndRecoversFromStoredStart() {
        open()
        compose.onNodeWithText("Rest timer").assertDoesNotExist()
        compose.onNodeWithText("+30s").assertDoesNotExist()
        val first = clock()
        assertTrue(first.startsWith("Session elapsed time: 12:"))
        // Wall time supplies elapsed duration; Compose's test clock drives the delayed effect.
        Thread.sleep(1100)
        compose.mainClock.advanceTimeBy(1100)
        compose.waitForIdle()
        assertNotEquals(first, clock())
        compose.runOnUiThread { compose.activity.viewModelStore.clear() }
        compose.activityRule.scenario.recreate()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Session elapsed time:", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(clock().startsWith("Session elapsed time: 12:"))
        runBlocking { assertEquals(start, repository.snapshot().active!!.startedAt) }
    }
}
