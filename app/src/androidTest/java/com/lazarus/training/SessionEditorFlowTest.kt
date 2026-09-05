package com.lazarus.training

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.lazarus.training.data.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class SessionEditorFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val repository get() = (compose.activity.application as LazarusApplication).repository
    @Before fun fixture() = runBlocking {
        check(compose.activity.packageName.endsWith(".uitest.debug"))
        repository.restore(Backup(exercises = listOf(Exercise("e", "Bench press", "Chest")),
            workouts = listOf(Workout("old", "Workout", 1000, 2000)),
            entries = listOf(WorkoutExercise("entry", "old", "e", 0)),
            sets = listOf(WorkoutSet("s", "entry", 0, "60", "10", completed = true))))
    }
    @After fun discardTestDraft() = runBlocking { repository.discardHistoryEdit() }
    private fun homeReady() { compose.waitUntil(10_000) { compose.onAllNodesWithText("Start workout").fetchSemanticsNodes().isNotEmpty() } }
    private fun openEditor() {
        homeReady()
        compose.onNodeWithText("History").performClick()
        compose.onNodeWithText("Bench press").performClick()
        compose.onNodeWithContentDescription("Edit session").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Save").fetchSemanticsNodes().isNotEmpty() }
    }
    @Test fun removeExerciseIsConfirmedAndLeavesLibraryUntouched() {
        homeReady()
        compose.onNodeWithText("Start workout").performClick()
        compose.onNodeWithText("Add exercise").performClick()
        compose.onNodeWithText("Bench press").performClick()
        compose.onNodeWithContentDescription("Exercise options, Bench press").performClick()
        compose.onNodeWithText("Remove exercise").performClick()
        compose.onNodeWithText("Keep exercise").performClick()
        compose.onNodeWithContentDescription("Weight in kg, set 1, Bench press").assertExists()
        compose.onNodeWithContentDescription("Exercise options, Bench press").performClick()
        compose.onNodeWithText("Remove exercise").performClick()
        compose.onNodeWithText("Remove exercise").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Exercise options, Bench press").fetchSemanticsNodes().isEmpty() }
        runBlocking {
            val data = repository.snapshot()
            assertEquals(1, data.exercises.size)
            assertTrue(data.workoutSets(data.active!!.id).isEmpty())
            assertEquals(1, data.workoutSets("old").size)
        }
    }
    @Test fun editSurvivesRecreationAndSaveDoesNotCelebrateOrStartTimer() {
        openEditor()
        compose.onNodeWithContentDescription("Weight in kg, set 1, Bench press").assertIsEnabled().performTextReplacement("65")
        compose.onNodeWithContentDescription("Reps in reserve, set 1, Bench press").performImeAction()
        compose.waitUntil(10_000) { runBlocking { repository.historyEdit()?.draft?.sets?.first()?.weight == "65" } }
        runBlocking { assertEquals("60", repository.snapshot().sets.single().weight) }
        // Force a fresh ViewModel so this exercises Room recovery, not just retained memory.
        compose.runOnUiThread { compose.activity.viewModelStore.clear() }
        compose.activityRule.scenario.recreate()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Weight in kg, set 1, Bench press").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Weight in kg, set 1, Bench press").assertTextContains("65")
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Edit session").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("PR").assertDoesNotExist()
        runBlocking {
            val data = repository.snapshot()
            assertEquals("65", data.sets.single().weight)
            assertEquals(2000L, data.workouts.single().completedAt)
            assertNull(data.workouts.single().restEndsAt)
            assertNull(repository.historyEdit())
        }
    }
    @Test fun historicalSwipeStaysInTheDraftUntilSave() {
        homeReady()
        compose.onNodeWithText("History").performClick()
        compose.onNodeWithText("Bench press").performClick()
        compose.onNodeWithTag("swipe-set-s").assertDoesNotExist()
        compose.onNodeWithContentDescription("Edit session").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("swipe-set-s").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("swipe-set-s").performTouchInput { swipeLeft() }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("swipe-set-s").fetchSemanticsNodes().isEmpty() }
        runBlocking {
            assertTrue(repository.historyEdit()!!.draft.sets.isEmpty())
            assertEquals("60", repository.backup().sets.single().weight)
        }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Discard edits").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Edit session").fetchSemanticsNodes().isNotEmpty() }
        runBlocking { assertEquals(1, repository.snapshot().sets.size); assertNull(repository.historyEdit()) }
    }

    @Test fun backAllowsKeepingOrDiscardingEdits() {
        openEditor()
        compose.onNodeWithContentDescription("Weight in kg, set 1, Bench press").performTextReplacement("70")
        compose.onNodeWithContentDescription("Reps in reserve, set 1, Bench press").performImeAction()
        compose.waitUntil(10_000) { runBlocking { repository.historyEdit()?.draft?.sets?.first()?.weight == "70" } }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithText("Save").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Discard edits").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Edit session").fetchSemanticsNodes().isNotEmpty() }
        runBlocking { assertEquals("60", repository.snapshot().sets.single().weight); assertNull(repository.historyEdit()) }
    }
}
