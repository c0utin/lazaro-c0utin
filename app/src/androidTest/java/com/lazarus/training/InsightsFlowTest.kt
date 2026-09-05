package com.lazarus.training

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.lazarus.training.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class InsightsFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Before fun fixture() = runBlocking {
        check(compose.activity.packageName.endsWith(".uitest.debug"))
        (compose.activity.application as LazarusApplication).repository.restore(Backup(
            exercises = listOf(Exercise("e", "Bench press", "Chest")),
            workouts = listOf(Workout("old", "Workout", 1000, 2000)),
            entries = listOf(WorkoutExercise("old-entry", "old", "e", 0)),
            sets = listOf(WorkoutSet("old-set", "old-entry", 0, "60", "10", completed = true)),
        ))
    }
    @Test fun exerciseOpensInsightsAndHistoryDeletionRequiresConfirmation() {
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Start workout").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Exercises").performClick()
        compose.onNodeWithText("Bench press").performClick()
        compose.onNodeWithText("BEST EST. 1RM · KG").assertIsDisplayed()
        compose.onNodeWithTag("exercise-insights").performScrollToNode(hasText("Best by reps"))
        compose.onNodeWithText("Best by reps").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("History").performClick()
        compose.onNodeWithText("Bench press").performClick()
        compose.onNodeWithContentDescription("Delete session").performClick()
        compose.onNodeWithText("Keep session").performClick()
        compose.onNodeWithText("Workout complete").assertIsDisplayed()
        compose.onNodeWithContentDescription("Delete session").performClick()
        compose.onNodeWithText("Delete session").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Nothing logged yet").fetchSemanticsNodes().isNotEmpty() }
    }
    @Test fun setShowsPreviousAndBenchmarkThenCelebratesAPr() {
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Start workout").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Start workout").performClick()
        compose.onNodeWithText("Add exercise").performClick()
        compose.onNodeWithText("Bench press").performClick()
        compose.onNodeWithText("ALL-TIME BENCHMARK").assertIsDisplayed()
        compose.onNodeWithText("Previous set: 60 kg × 10", substring = true).assertExists()
        compose.onNodeWithContentDescription("Weight in kg, set 1, Bench press").performTextReplacement("65")
        compose.onNodeWithContentDescription("Reps in reserve, set 1, Bench press").performImeAction()
        compose.onNodeWithContentDescription("Complete set 1, Bench press").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("NEW PERSONAL RECORD").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Nice").performClick()
        compose.onNodeWithContentDescription("Uncheck set 1, Bench press").performClick()
        compose.onNodeWithContentDescription("Complete set 1, Bench press").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("NEW PERSONAL RECORD").assertDoesNotExist()
    }
}
