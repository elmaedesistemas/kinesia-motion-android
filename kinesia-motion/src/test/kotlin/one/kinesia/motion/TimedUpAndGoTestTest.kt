//
//  TimedUpAndGoTestTest.kt
//  KinesiaMotion (Android)
//
//  Created by Deiby Mejia Ruiz on 20/12/26.
//
//  The Timed Up and Go on synthetic side-view poses. Same cases as TimedUpAndGoTestTests.swift.
//

package one.kinesia.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun legPose(thigh: Double, knee: Double, time: Double): Pose {
    val r = PI / 180
    val hip = Point(0.0, 300.0)
    val kneePoint = Point(hip.x + 200 * sin(thigh * r), hip.y + 200 * cos(thigh * r))
    val shin = thigh - knee
    val ankle = Point(kneePoint.x + 200 * sin(shin * r), kneePoint.y + 200 * cos(shin * r))
    return Pose(
        points = mapOf(Joint.RIGHT_HIP to hip, Joint.RIGHT_KNEE to kneePoint, Joint.RIGHT_ANKLE to ankle),
        timestamp = time,
        confidence = mapOf(Joint.RIGHT_HIP to 0.9, Joint.RIGHT_KNEE to 0.9, Joint.RIGHT_ANKLE to 0.9),
    )
}

private fun empty(time: Double) = Pose(points = emptyMap(), timestamp = time)

/** From [a] to [b] (0 = seated, 1 = standing) over [seconds], at 24 FPS. */
private fun move(a: Double, b: Double, start: Double, seconds: Double): List<Pose> {
    val frames = (seconds * 24).toInt()
    return (0 until frames).map { i ->
        val up = a + (b - a) * i / maxOf(frames - 1, 1)
        legPose(90 * (1 - up), 90 * (1 - up), start + i / 24.0)
    }
}

private fun hold(up: Double, start: Double, seconds: Double) = move(up, up, start, seconds)

private fun makeTest(timeLimit: Double = 120.0) = TimedUpAndGoTest(smoothing = 1.0, timeLimit = timeLimit)

private fun TimedUpAndGoTest.run(poses: List<Pose>) = poses.flatMap { process(it) }

private fun List<TimedUpAndGoTest.Event>.result() = filterIsInstance<TimedUpAndGoTest.Event.Finished>().firstOrNull()?.result

class TimedUpAndGoTestTest {
    @Test fun becomesReadyOnceSeatedAndStill() {
        val test = makeTest()
        assertEquals(listOf<TimedUpAndGoTest.Event>(TimedUpAndGoTest.Event.Ready), test.run(hold(0.0, 0.0, 1.0)))
        assertTrue(test.isReady)
    }

    @Test fun doesNotStartUnlessSeated() {
        val test = makeTest()
        test.process(legPose(0.0, 0.0, 0.0))
        assertFalse(test.start(0.0))
    }

    /** Up in 1.5 s, out of view for 6 s, back standing for 1 s, sits in 1 s: about 9.5 s. */
    @Test fun timesUpWalkAndSitDown() {
        val test = makeTest()
        test.run(hold(0.0, 0.0, 1.0))
        assertTrue(test.start(1.0))
        val events = test.run(move(0.0, 1.0, 1.0, 1.5)) +
            test.run((0 until 144).map { empty(2.5 + it / 24.0) }) +
            test.run(hold(1.0, 8.5, 1.0)) +
            test.run(move(1.0, 0.0, 9.5, 1.0)) +
            test.run(hold(0.0, 10.5, 1.0))
        val stood = events.filterIsInstance<TimedUpAndGoTest.Event.StoodUp>()
        assertEquals(1, stood.size)
        assertTrue(abs(stood[0].after - 1.2) < 0.2)
        val result = assertNotNull(events.result())
        assertTrue(abs(result.seconds - 9.25) < 0.2, "seconds ${result.seconds}")
        assertFalse(result.endedByHand)
        assertFalse(result.reachedTimeLimit)
        assertTrue(result.sitSeconds!! > 0 && result.sitSeconds!! < 1.5)
        assertTrue(result.trackedShare < 0.6)
        assertFalse(result.atFallRisk)
    }

    @Test fun aQuickSitBackDoesNotFinish() {
        val test = makeTest()
        test.run(hold(0.0, 0.0, 1.0))
        test.start(1.0)
        val events = test.run(move(0.0, 1.0, 1.0, 0.5)) + test.run(move(1.0, 0.0, 1.5, 0.5)) + test.run(hold(0.0, 2.0, 2.0))
        assertNull(events.result())
        assertTrue(test.isRunning)
    }

    @Test fun stoppedByHandKeepsTheTimeSoFar() {
        val test = makeTest()
        test.run(hold(0.0, 0.0, 1.0))
        test.start(1.0)
        test.run(move(0.0, 1.0, 1.0, 1.0))
        val result = assertNotNull(test.stop(14.0))
        assertEquals(13.0, result.seconds)
        assertTrue(result.endedByHand)
        assertNull(result.sitSeconds)
        assertTrue(result.atFallRisk)
    }

    @Test fun endsAtTheTimeLimit() {
        val test = makeTest(timeLimit = 5.0)
        test.run(hold(0.0, 0.0, 1.0))
        test.start(1.0)
        val events = test.run(move(0.0, 1.0, 1.0, 1.0)) + test.run((0 until 120).map { empty(2 + it / 24.0) }) + test.run(hold(1.0, 7.0, 0.5))
        val result = assertNotNull(events.result())
        assertEquals(5.0, result.seconds)
        assertTrue(result.reachedTimeLimit)
    }

    @Test fun fallRiskCutoffIsTwelveSeconds() {
        assertFalse(TimedUpAndGoNorms.isAtFallRisk(11.9))
        assertTrue(TimedUpAndGoNorms.isAtFallRisk(12.0))
    }
}
