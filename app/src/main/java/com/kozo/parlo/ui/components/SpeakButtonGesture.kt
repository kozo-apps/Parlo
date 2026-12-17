package com.kozo.parlo.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import com.kozo.parlo.domain.model.SpeakerSide

/**
 * Single deterministic pointer-input gesture modifier shared by BOTH fixed User-side
 * speak buttons (User and Local).
 *
 * Uses `awaitEachGesture` with `rememberUpdatedState` callbacks so recompositions during
 * recording or pane-weight animations never cancel an active hold gesture.
 */
fun Modifier.speakButtonGesture(
    speaker: SpeakerSide,
    onPressDown: () -> Unit,
    onPressUp: () -> Unit,
    onPressCancel: () -> Unit,
): Modifier = composed {
    val currentDown by rememberUpdatedState(onPressDown)
    val currentUp by rememberUpdatedState(onPressUp)
    val currentCancel by rememberUpdatedState(onPressCancel)

    pointerInput(speaker) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            currentDown()
            val upEvent = waitForUpOrCancellation()
            if (upEvent != null) {
                currentUp()
            } else {
                currentCancel()
            }
        }
    }
}

fun formatStorageSize(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0)
    } else if (mb >= 10.0) {
        String.format(java.util.Locale.US, "%.0f MB", mb)
    } else {
        String.format(java.util.Locale.US, "%.1f MB", mb)
    }
}
