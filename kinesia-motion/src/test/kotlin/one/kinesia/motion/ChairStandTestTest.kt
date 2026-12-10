//
//  ChairStandTestTest.kt
//  KinesiaMotion (Android)
//
//  Created by Deiby Mejia Ruiz on 9/12/26.
//
//  The 30-second chair stand test on synthetic side-view poses. Same cases as ChairStandTestTests.swift.
//

package one.kinesia.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The right leg seen from the side (y down): thigh at [thigh]° from vertical, knee bent [knee]°. */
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

/** Seated → standing → seated, [seconds] long, at 24 FPS. */
private fun standCycle(start: Double, seconds: Double = 2.0): List<Pose> {
    val frames = (seconds * 24).toInt()
    return (0 until frames).map { i ->
        val t = i.toDouble() / frames
        val up = 1 - abs(2 * t - 1)
        legPose(90 * (1 - up), 90 * (1 - up), start + i / 24.0)
    }
}

private fun seated(start: Double, seconds: Double): List<Pose> =
    (0 until (seconds * 24).toInt()).map { legPose(90.0, 90.0, start + it / 24.0) }

private fun makeTest() = ChairStandTest(smoothing = 1.0)

class ChairStandTestTest {
    @Test
    fun becomesReadyOnceSeatedAndStill() {
        val test = makeTest()
        val events = seated(0.0, 1.0).flatMap { test.process(it) }
        assertEquals(listOf<ChairStandTest.Event>(ChairStandTest.Event.Ready), events)
        assertTrue(test.isReady)
    }

    @Test
    fun doesNotStartUnlessSeated() {
        val test = makeTest()
        test.process(legPose(0.0, 0.0, 0.0))
        assertFalse(test.start(0.0))
    }

    @Test
    fun countsEveryFullStandInThirtySeconds() {
        val test = makeTest()
        seated(0.0, 1.0).forEach { test.process(it) }
        assertTrue(test.start(1.0))

        var finished: ChairStandResult? = null
        var time = 1.0
        repeat(12) {
            standCycle(time).forEach { pose ->
                test.process(pose).filterIsInstance<ChairStandTest.Event.Finished>().forEach { finished = it.result }
            }
            time += 2
        }
        seated(time, 8.0).forEach { pose ->
            test.process(pose).filterIsInstance<ChairStandTest.Event.Finished>().forEach { finished = it.result }
        }

        assertEquals(12, finished?.stands)
        assertEquals(12, finished?.standTimes?.size)
        assertEquals(false, finished?.countedHalfStand)
        assertEquals(true, finished?.isComplete)
        assertTrue((finished?.trackedShare ?: 0.0) > 0.99)
    }

    @Test
    fun aHalfStandDoesNotCount() {
        val test = makeTest()
        seated(0.0, 1.0).forEach { test.process(it) }
        test.start(1.0)
        generateSequence(90.0) { it - 5 }.takeWhile { it >= 40 }.forEachIndexed { i, angle ->
            test.process(legPose(angle, angle, 1 + i / 24.0))
        }
        seated(2.0, 1.0).forEach { test.process(it) }
        assertEquals(0, test.stands)
    }

    @Test
    fun thighUpButKneeBentIsNotStanding() {
        val test = makeTest()
        seated(0.0, 1.0).forEach { test.process(it) }
        test.start(1.0)
        test.process(legPose(10.0, 60.0, 1.5))
        assertEquals(0, test.stands)
        assertEquals(ChairStandTest.Posture.RISING, test.posture)
    }

    @Test
    fun moreThanHalfwayUpAtTheEndCounts() {
        val test = makeTest()
        seated(0.0, 1.0).forEach { test.process(it) }
        test.start(1.0)
        seated(1.0, 29.5).forEach { test.process(it) }
        val result = test.process(legPose(35.0, 40.0, 31.0))
            .filterIsInstance<ChairStandTest.Event.Finished>().firstOrNull()?.result
        assertEquals(1, result?.stands)
        assertEquals(true, result?.countedHalfStand)
    }

    @Test
    fun stoppingEarlyReturnsWhatWasCounted() {
        val test = makeTest()
        seated(0.0, 1.0).forEach { test.process(it) }
        test.start(1.0)
        standCycle(1.0).forEach { test.process(it) }
        val result = test.stop(10.0)
        assertEquals(1, result?.stands)
        assertEquals(false, result?.isComplete)
    }

    @Test
    fun norms() {
        assertEquals(10, ChairStandNorms.belowAverageCutoff(72, ReferenceSex.FEMALE))
        assertEquals(12, ChairStandNorms.belowAverageCutoff(72, ReferenceSex.MALE))
        assertNull(ChairStandNorms.belowAverageCutoff(45, ReferenceSex.FEMALE))
        assertEquals(true, ChairStandNorms.isBelowAverage(9, 82, ReferenceSex.MALE))
        assertEquals(false, ChairStandNorms.isBelowAverage(10, 82, ReferenceSex.MALE))
    }
}
