package com.lazarus.training.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
fun SwipeSetRow(id: String, index: Int, exercise: String, editable: Boolean, onDelete: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (!editable) { Column(content = content); return }
    val focus = LocalFocusManager.current
    val delete by rememberUpdatedState(onDelete)
    // Gesture state is deliberately not saveable: recreation must never replay a delete.
    val state = remember(id) { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled) { it * 0.6f } }
    LaunchedEffect(state.settledValue) {
        if (state.settledValue == SwipeToDismissBoxValue.EndToStart) {
            focus.clearFocus()
            delete()
            // Room owns removal. If the write fails, return the surviving row to its place.
            state.reset()
        }
    }
    SwipeToDismissBox(state, modifier = Modifier.clipToBounds().testTag("swipe-set-$id").semantics {
        customActions = listOf(CustomAccessibilityAction("Delete set $index, $exercise") { focus.clearFocus(); delete(); true })
    }, enableDismissFromStartToEnd = false, backgroundContent = {
        if (state.dismissDirection != SwipeToDismissBoxValue.Settled) Row(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.error).padding(horizontal = 20.dp).clearAndSetSemantics {},
            horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.onError)
        }
    }) {
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow), content = content)
    }
}
