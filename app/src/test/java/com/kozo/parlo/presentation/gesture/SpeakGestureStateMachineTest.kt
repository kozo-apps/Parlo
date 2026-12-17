package com.kozo.parlo.presentation.gesture

import com.kozo.parlo.domain.model.RecordingMode
import com.kozo.parlo.domain.model.SpeakerSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpeakGestureStateMachineTest {

    @Test
    fun holdToTalk_releaseAtOrAfterThreshold_stopsImmediatelyWithNoExtraTap() {
        val sm = SpeakGestureStateMachine(holdThresholdMs = 250L)

        val downAction = sm.onPointerDown(SpeakerSide.USER, nowMs = 1_000L)
        assertEquals(SpeakGestureStateMachine.Action.StartCapture(SpeakerSide.USER, cancelledPrior = false), downAction)
        assertEquals(RecordingMode.HOLD_TO_TALK, sm.currentRecordingMode())

        // Release at exactly 250 ms -> immediately stops & runs final translation
        val upAction = sm.onPointerUp(SpeakerSide.USER, nowMs = 1_250L)
        assertEquals(SpeakGestureStateMachine.Action.StopAndFinalize(SpeakerSide.USER), upAction)
        assertEquals(RecordingMode.PROCESSING, sm.currentRecordingMode())

        sm.onProcessingComplete()
        assertEquals(RecordingMode.IDLE, sm.currentRecordingMode())
        assertNull(sm.activeSpeaker())
    }

    @Test
    fun tapToToggle_quickTapLocksHandsFree_singleNextTapStopsWithoutDoubleTap() {
        val sm = SpeakGestureStateMachine(holdThresholdMs = 250L)

        // First quick tap (< 250 ms) starts recording immediately and locks hands-free on release
        assertEquals(
            SpeakGestureStateMachine.Action.StartCapture(SpeakerSide.LOCAL, cancelledPrior = false),
            sm.onPointerDown(SpeakerSide.LOCAL, nowMs = 2_000L),
        )
        assertEquals(
            SpeakGestureStateMachine.Action.LockHandsFree(SpeakerSide.LOCAL),
            sm.onPointerUp(SpeakerSide.LOCAL, nowMs = 2_120L),
        )
        assertEquals(RecordingMode.HANDS_FREE_LOCKED, sm.currentRecordingMode())
        assertEquals(SpeakerSide.LOCAL, sm.activeSpeaker())

        // Single subsequent tap stops recording immediately and runs final translation
        assertEquals(
            SpeakGestureStateMachine.Action.StopAndFinalize(SpeakerSide.LOCAL),
            sm.onPointerDown(SpeakerSide.LOCAL, nowMs = 5_000L),
        )
        assertEquals(RecordingMode.PROCESSING, sm.currentRecordingMode())

        // Lifting the finger from that stop tap must NOT re-trigger capture or lock
        assertEquals(
            SpeakGestureStateMachine.Action.None,
            sm.onPointerUp(SpeakerSide.LOCAL, nowMs = 5_080L),
        )
        assertEquals(RecordingMode.PROCESSING, sm.currentRecordingMode())
    }

    @Test
    fun switchingButtons_cancelsPriorHandsFreeAndStartsNewSpeaker() {
        val sm = SpeakGestureStateMachine(holdThresholdMs = 250L)

        sm.onPointerDown(SpeakerSide.USER, nowMs = 1_000L)
        sm.onPointerUp(SpeakerSide.USER, nowMs = 1_100L)
        assertEquals(RecordingMode.HANDS_FREE_LOCKED, sm.currentRecordingMode())

        // Pressing Local button while User is hands-free cancels User and starts Local
        val switchAction = sm.onPointerDown(SpeakerSide.LOCAL, nowMs = 2_000L)
        assertEquals(
            SpeakGestureStateMachine.Action.StartCapture(SpeakerSide.LOCAL, cancelledPrior = true),
            switchAction,
        )
        assertEquals(SpeakerSide.LOCAL, sm.activeSpeaker())
        assertEquals(RecordingMode.HOLD_TO_TALK, sm.currentRecordingMode())
    }

    @Test
    fun switchingButtons_whileProcessing_cancelsPriorInferenceAndStartsCapture() {
        val sm = SpeakGestureStateMachine(holdThresholdMs = 250L)

        sm.onPointerDown(SpeakerSide.USER, nowMs = 1_000L)
        sm.onPointerUp(SpeakerSide.USER, nowMs = 1_400L)
        assertEquals(RecordingMode.PROCESSING, sm.currentRecordingMode())

        val action = sm.onPointerDown(SpeakerSide.LOCAL, nowMs = 1_500L)
        assertEquals(
            SpeakGestureStateMachine.Action.StartCapture(SpeakerSide.LOCAL, cancelledPrior = true),
            action,
        )
        assertEquals(SpeakerSide.LOCAL, sm.activeSpeaker())
    }

    @Test
    fun pointerCancel_shortHoldCancelsCleanly_longHoldFinalizes() {
        val sm = SpeakGestureStateMachine(holdThresholdMs = 250L)

        sm.onPointerDown(SpeakerSide.USER, nowMs = 1_000L)
        assertEquals(
            SpeakGestureStateMachine.Action.CancelCapture(SpeakerSide.USER),
            sm.onPointerCancel(SpeakerSide.USER, nowMs = 1_100L),
        )
        assertEquals(RecordingMode.IDLE, sm.currentRecordingMode())

        sm.onPointerDown(SpeakerSide.LOCAL, nowMs = 2_000L)
        assertEquals(
            SpeakGestureStateMachine.Action.StopAndFinalize(SpeakerSide.LOCAL),
            sm.onPointerCancel(SpeakerSide.LOCAL, nowMs = 2_400L),
        )
        assertEquals(RecordingMode.PROCESSING, sm.currentRecordingMode())
    }
}
