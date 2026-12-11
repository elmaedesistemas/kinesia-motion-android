package one.kinesia.motion

import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun makeEngine(): RepEngine =
    RepEngine(ExerciseLibrary.elbowFlexion, BodySide.RIGHT).also { it.smoothing = 1.0 } // deterministic tests

class RepEngineTest {
    @Test fun cleanRepCounts() {
        val engine = makeEngine()
        val events = oneRep(130.0).flatMap { engine.process(it) }

        assertEquals(1, engine.count)
        assertTrue(isClose(engine.reps.first().peak, 130.0))
        assertTrue(events.any { it is MotionEvent.RepCompleted })
    }

    @Test fun swingingTheShoulderDoesNotCount() {
        val engine = makeEngine()
        val events = oneRep(130.0, upperArm = 60.0).flatMap { engine.process(it) }

        assertEquals(0, engine.count)
        assertTrue(FormFeedback.KEEP_UPPER_ARM_STILL in engine.rejected.first().faults)
        assertTrue(MotionEvent.FormFault(FormFeedback.KEEP_UPPER_ARM_STILL) in events)
    }

    @Test fun liveCueFiresOncePerRep() {
        val engine = makeEngine()
        val events = oneRep(130.0, upperArm = 60.0).flatMap { engine.process(it) }
        assertEquals(1, events.count { it == MotionEvent.FormFault(FormFeedback.KEEP_UPPER_ARM_STILL) })
    }

    @Test fun partialMovementIsIgnored() {
        val engine = makeEngine()
        val events = oneRep(70.0).flatMap { engine.process(it) }

        assertEquals(0, engine.count)
        assertTrue(engine.rejected.isEmpty())
        assertTrue(events.isEmpty())
    }

    @Test fun threeRepsInARow() {
        val engine = makeEngine()
        val poses = oneRep(120.0) + oneRep(125.0, startingAt = 2.0) + oneRep(130.0, startingAt = 4.0)
        poses.forEach { engine.process(it) }

        assertEquals(3, engine.count)
        assertEquals(listOf(120, 125, 130), engine.peaks.map { it.roundToInt() })
    }

    @Test fun missingJointsAreNotPunished() {
        val engine = makeEngine()
        val pose = Pose(mapOf(Joint.RIGHT_SHOULDER to Point.ZERO), 0.0)
        assertTrue(engine.process(pose).isEmpty())
        assertNull(engine.value)
    }

    /** Seen on device (5/12/26): elbow raised in side view, arm lost on most frames, a 3-frame rep counted. */
    @Test fun repSeenOnTooFewFramesDoesNotCount() {
        val engine = makeEngine()
        listOf(10.0, 140.0, 140.0, 10.0).forEachIndexed { i, f -> engine.process(elbowPose(f, time = i * 0.1)) }
        assertEquals(0, engine.count)
        assertEquals(true, engine.rejected.first().lostTracking)
        assertTrue(engine.rejected.first().faults.isEmpty())
    }

    @Test fun repWithALongGapDoesNotCount() {
        val engine = makeEngine()
        // Rising for 0.4 s, then nothing for 0.8 s (arm out of sight), then back down.
        listOf(10.0, 50.0, 90.0, 120.0, 140.0).forEachIndexed { i, f -> engine.process(elbowPose(f, time = i * 0.1)) }
        listOf(120.0, 80.0, 40.0, 10.0).forEachIndexed { i, f -> engine.process(elbowPose(f, time = 1.2 + i * 0.1)) }
        assertEquals(0, engine.count)
        assertEquals(true, engine.rejected.first().lostTracking)
    }

    @Test fun repSeenMostlyAtLowConfidenceDoesNotCount() {
        val engine = makeEngine()
        oneRep(130.0).forEachIndexed { i, pose ->
            val value = if (i % 4 == 0) 0.9 else 0.35
            engine.process(pose.copy(confidence = pose.points.keys.associateWith { value }))
        }
        assertEquals(0, engine.count)
        assertEquals(true, engine.rejected.first().lostTracking)
    }

    @Test fun steadyRepIsWellTracked() {
        val engine = makeEngine()
        oneRep(130.0).forEach { engine.process(it) }
        assertEquals(false, engine.reps.first().lostTracking)
    }

    /** Seen on device (9/12/26): elbow flexion facing the camera, waving the hand counted 31 reps. */
    @Test fun repDoneStandingTheWrongWayDoesNotCount() {
        val engine = makeEngine()
        engine.viewIssue = SetupIssue.TURN_SIDEWAYS
        oneRep(130.0).forEach { engine.process(it) }
        assertEquals(0, engine.count)
        assertEquals(SetupIssue.TURN_SIDEWAYS, engine.rejected.first().viewIssue)
    }

    @Test fun framingIssuesDoNotRejectReps() {
        val engine = makeEngine()
        engine.viewIssue = SetupIssue.STEP_BACK
        oneRep(130.0).forEach { engine.process(it) }
        assertEquals(1, engine.count)
        assertNull(engine.reps.first().viewIssue)
    }

    /** Seen on device (9/12/26): a fast arm blurs the wrist, and the guessed wrist read as a bent elbow. */
    @Test fun formIsNotJudgedOnJointsTheDetectorIsUnsureOf() {
        fun raise(wristConfidence: Double): RepEngine {
            val engine = RepEngine(ExerciseLibrary.shoulderFlexion, BodySide.RIGHT).also { it.smoothing = 1.0 }
            val up = generateSequence(0.0) { it + 10 }.takeWhile { it <= 150 }.toList()
            (up + up.reversed().drop(1)).forEachIndexed { i, angle ->
                val pose = elbowPose(flexion = 60.0, upperArm = angle, time = i / 24.0)
                engine.process(pose.copy(confidence = mapOf(
                    Joint.RIGHT_SHOULDER to 0.9, Joint.RIGHT_ELBOW to 0.9, Joint.RIGHT_WRIST to wristConfidence,
                )))
            }
            return engine
        }
        assertEquals(1, raise(wristConfidence = 0.2).count)
        assertTrue(FormFeedback.KEEP_ELBOW_STRAIGHT in raise(wristConfidence = 0.9).rejected.first().faults)
    }

    @Test fun resetStartsOver() {
        val engine = makeEngine()
        oneRep(130.0).forEach { engine.process(it) }
        engine.reset()
        assertEquals(0, engine.count)
        assertEquals(0.0, engine.best)
        assertNull(engine.value)
    }
}
