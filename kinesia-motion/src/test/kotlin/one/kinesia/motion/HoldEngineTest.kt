package one.kinesia.motion

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Elbow flexion as a hold, so the existing test poses can drive it. */
private val elbowHold = ExerciseDefinition(
    id = "test.elbow.hold",
    region = BodyRegion.ELBOW,
    view = CameraView.SIDE,
    kind = ExerciseDefinition.Kind.Hold(threshold = 30.0, seconds = 2.0),
    primary = Measure.Flexion("shoulder", "elbow", "wrist"),
    rules = ExerciseLibrary.elbowFlexion.rules,
    defaultTarget = 120.0,
)

private fun makeEngine(): RepEngine =
    RepEngine(elbowHold, BodySide.RIGHT).also { it.smoothing = 1.0 }

/** Climbs to [angle] in 10° steps, holds it for [seconds], then drops back to 0. ~24 FPS. */
private fun holdPoses(angle: Double, seconds: Double, upperArm: Double = 0.0, startingAt: Double = 0.0): List<Pose> {
    val angles = generateSequence(0.0) { it + 10 }.takeWhile { it < angle }.toList() +
        List((seconds * 24).toInt() + 1) { angle } +
        0.0
    return angles.mapIndexed { index, value -> elbowPose(value, upperArm, startingAt + index / 24.0) }
}

class HoldEngineTest {
    @Test fun steadyHoldCounts() {
        val engine = makeEngine()
        val events = holdPoses(110.0, 2.2).flatMap { engine.process(it) }

        assertEquals(1, engine.count)
        assertTrue(isClose(engine.reps.first().peak, 110.0))
        assertTrue(engine.reps.first().duration >= 2)
        assertEquals(MotionEvent.HoldStarted, events.first())
        assertTrue(events.any { it is MotionEvent.RepCompleted })
        assertNull(engine.holdProgress)
    }

    @Test fun letGoTooSoonIsIgnored() {
        val engine = makeEngine()
        val events = holdPoses(110.0, 1.0).flatMap { engine.process(it) }

        assertEquals(0, engine.count)
        assertTrue(engine.rejected.isEmpty())
        assertTrue(events.none { it is MotionEvent.RepCompleted })
    }

    @Test fun progressGrowsWhileHolding() {
        val engine = makeEngine()
        // Climb (11 frames) plus one second at the top.
        holdPoses(110.0, 2.2).take(11 + 24).forEach { engine.process(it) }
        val progress = engine.holdProgress ?: 0.0
        assertTrue(progress > 0.4 && progress < 0.6, "$progress")
    }

    @Test fun driftingRestartsTheClock() {
        val engine = makeEngine()
        // 1.5 s at 80°, then pushes on to 110° for 1.5 s: neither stretch reaches 2 s.
        val low = (0 until 36).map { elbowPose(80.0, time = it / 24.0) }
        val high = (36 until 72).map { elbowPose(110.0, time = it / 24.0) }
        (low + high).forEach { engine.process(it) }
        assertEquals(0, engine.count)
    }

    @Test fun oneHoldPerTrip() {
        val engine = makeEngine()
        // Stays up for 5 s: still a single hold until the patient goes back to rest.
        holdPoses(110.0, 5.0).forEach { engine.process(it) }
        assertEquals(1, engine.count)

        holdPoses(115.0, 2.2, startingAt = 10.0).forEach { engine.process(it) }
        assertEquals(2, engine.count)
    }

    @Test fun cheatingDuringTheHoldRejectsIt() {
        val engine = makeEngine()
        val events = holdPoses(110.0, 2.2, upperArm = 60.0).flatMap { engine.process(it) }

        assertEquals(0, engine.count)
        assertTrue(FormFeedback.KEEP_UPPER_ARM_STILL in engine.rejected.first().faults)
        assertTrue(MotionEvent.FormFault(FormFeedback.KEEP_UPPER_ARM_STILL) in events)
    }

    @Test fun holdRoundTripsThroughJSON() {
        val text = Json.encodeToString(ExerciseDefinition.serializer(), elbowHold)
        assertTrue(text.contains(""""hold":{"""), text)
        assertEquals(elbowHold, Json.decodeFromString(ExerciseDefinition.serializer(), text))
    }
}
