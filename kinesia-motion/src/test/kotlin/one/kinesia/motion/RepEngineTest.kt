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

    @Test fun resetStartsOver() {
        val engine = makeEngine()
        oneRep(130.0).forEach { engine.process(it) }
        engine.reset()
        assertEquals(0, engine.count)
        assertEquals(0.0, engine.best)
        assertNull(engine.value)
    }
}
