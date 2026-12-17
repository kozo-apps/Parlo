package com.kozo.parlo.presentation.gesture

import com.kozo.parlo.domain.model.RecordingMode
import com.kozo.parlo.domain.model.SpeakerSide

/**
 * Deterministic single-source-of-truth gesture state machine shared by both fixed User-side
 * speak buttons (User & Local).
 *
 * Rules:
 * - Hold-to-talk: Press starts recording immediately. Releasing after >= [holdThresholdMs]
 *   (default 250 ms) immediately stops recording and triggers final flush + translation.
 * - Tap-to-toggle: A quick tap (< [holdThresholdMs]) locks recording ON hands-free.
 *   One subsequent tap on the same button immediately stops recording and runs final translation.
 * - Preemption & switching: Pressing the OTHER button while holding, locked hands-free,
 *   or processing immediately cancels the prior capture/inference and starts capturing for the new side.
 */
class SpeakGestureStateMachine(
    private val holdThresholdMs: Long = DEFAULT_HOLD_THRESHOLD_MS,
) {
    sealed interface State {
        data object Idle : State
        data class Pressing(val speaker: SpeakerSide, val downTimeMs: Long) : State
        data class HandsFreeLocked(val speaker: SpeakerSide) : State
        data class Processing(val speaker: SpeakerSide) : State
    }

    sealed interface Action {
        data object None : Action
        data class StartCapture(
            val speaker: SpeakerSide,
            val cancelledPrior: Boolean,
        ) : Action

        data class LockHandsFree(val speaker: SpeakerSide) : Action
        data class StopAndFinalize(val speaker: SpeakerSide) : Action
        data class CancelCapture(val speaker: SpeakerSide) : Action
    }

    var state: State = State.Idle
        private set

    // Consumes the matching pointer-up after a hands-free stop tap so lifting the finger never re-triggers.
    private var suppressNextUpFor: SpeakerSide? = null

    fun onPointerDown(speaker: SpeakerSide, nowMs: Long): Action {
        suppressNextUpFor = null
        return when (val current = state) {
            is State.HandsFreeLocked -> {
                if (current.speaker == speaker) {
                    // Single tap stops hands-free recording immediately and runs final translation
                    state = State.Processing(speaker)
                    suppressNextUpFor = speaker
                    Action.StopAndFinalize(speaker)
                } else {
                    // Switching buttons cancels prior hands-free capture and starts the new speaker
                    state = State.Pressing(speaker, downTimeMs = nowMs)
                    Action.StartCapture(speaker = speaker, cancelledPrior = true)
                }
            }

            is State.Pressing -> {
                if (current.speaker == speaker) {
                    Action.None
                } else {
                    // Switching buttons cancels prior hold capture and starts the new speaker
                    state = State.Pressing(speaker, downTimeMs = nowMs)
                    Action.StartCapture(speaker = speaker, cancelledPrior = true)
                }
            }

            is State.Processing -> {
                // Pressing either button cancels pending inference and starts a fresh capture
                state = State.Pressing(speaker, downTimeMs = nowMs)
                Action.StartCapture(speaker = speaker, cancelledPrior = true)
            }

            State.Idle -> {
                state = State.Pressing(speaker, downTimeMs = nowMs)
                Action.StartCapture(speaker = speaker, cancelledPrior = false)
            }
        }
    }

    fun onPointerUp(speaker: SpeakerSide, nowMs: Long): Action {
        if (suppressNextUpFor == speaker) {
            suppressNextUpFor = null
            return Action.None
        }
        val current = state
        if (current !is State.Pressing || current.speaker != speaker) {
            return Action.None
        }
        val heldDurationMs = (nowMs - current.downTimeMs).coerceAtLeast(0L)
        return if (heldDurationMs >= holdThresholdMs) {
            state = State.Processing(speaker)
            Action.StopAndFinalize(speaker)
        } else {
            state = State.HandsFreeLocked(speaker)
            Action.LockHandsFree(speaker)
        }
    }

    fun onPointerCancel(speaker: SpeakerSide, nowMs: Long): Action {
        if (suppressNextUpFor == speaker) {
            suppressNextUpFor = null
            return Action.None
        }
        val current = state
        if (current !is State.Pressing || current.speaker != speaker) {
            return Action.None
        }
        val heldDurationMs = (nowMs - current.downTimeMs).coerceAtLeast(0L)
        return if (heldDurationMs >= holdThresholdMs) {
            state = State.Processing(speaker)
            Action.StopAndFinalize(speaker)
        } else {
            state = State.Idle
            Action.CancelCapture(speaker)
        }
    }

    fun onCaptureAborted() {
        suppressNextUpFor = null
        state = State.Idle
    }

    fun onProcessingComplete() {
        suppressNextUpFor = null
        if (state is State.Processing) {
            state = State.Idle
        }
    }

    fun currentRecordingMode(): RecordingMode = when (state) {
        State.Idle -> RecordingMode.IDLE
        is State.Pressing -> RecordingMode.HOLD_TO_TALK
        is State.HandsFreeLocked -> RecordingMode.HANDS_FREE_LOCKED
        is State.Processing -> RecordingMode.PROCESSING
    }

    fun activeSpeaker(): SpeakerSide? = when (val s = state) {
        State.Idle -> null
        is State.Pressing -> s.speaker
        is State.HandsFreeLocked -> s.speaker
        is State.Processing -> s.speaker
    }

    companion object {
        const val DEFAULT_HOLD_THRESHOLD_MS: Long = 250L
    }
}
