package com.lazarus.training

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lazarus.training.data.Backup
import com.lazarus.training.data.starterExercises
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkoutFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Before fun resetDebugFixture() = runBlocking {
        check(compose.activity.packageName.endsWith(".uitest.debug")) { "Run scripts/test-android.sh to isolate UI test data." }
        (compose.activity.application as LazarusApplication).repository.restore(
            Backup(exercises = starterExercises, workouts = emptyList(), entries = emptyList(), sets = emptyList())
        )
    }

    @Test fun logWorkoutRecreateActivityAndFinish() {
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Start workout").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Start workout").performClick()
        compose.onNodeWithText("Add exercise").performClick()
        compose.onNodeWithText("Search exercises").performTextInput("Barbell bench")
        compose.onNodeWithText("Barbell bench press").performClick()
        compose.onNodeWithContentDescription("Weight in kg, set 1, Barbell bench press").performTextInput("60")
        compose.onNodeWithContentDescription("Reps, set 1, Barbell bench press").performTextInput("10")
        compose.onNodeWithContentDescription("Reps in reserve, set 1, Barbell bench press").performImeAction()
        compose.onNodeWithContentDescription("Complete set 1, Barbell bench press").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Uncheck set 1, Barbell bench press").assertIsDisplayed()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithContentDescription("Uncheck set 1, Barbell bench press").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Resume workout").assertIsDisplayed().performClick()
        compose.onNodeWithText("Finish").performClick()
        compose.onNodeWithText("Save workout").performClick()
        compose.onNodeWithText("History").performClick()
        compose.onNodeWithText("Barbell bench press").assertIsDisplayed()
        compose.onNodeWithText("1 set  ·  600 kg volume").assertIsDisplayed()
    }
}
