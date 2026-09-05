package com.lazarus.training

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.lazarus.training.ui.SwipeSetRow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SwipeSetRowTest {
    @get:Rule val compose = createComposeRule()
    @Test fun rejectedWriteLeavesRowVisibleAndRetryable() {
        var attempts = 0
        compose.setContent {
            MaterialTheme {
                SwipeSetRow("test", 1, "Bench", true, onDelete = { attempts++ }) { Text("60 kg × 10") }
            }
        }
        compose.onNodeWithTag("swipe-set-test").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(1, attempts)
        compose.onNodeWithText("60 kg × 10").assertIsDisplayed()
        compose.onNodeWithTag("swipe-set-test").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(2, attempts)
        compose.onNodeWithText("60 kg × 10").assertIsDisplayed()
    }
}
