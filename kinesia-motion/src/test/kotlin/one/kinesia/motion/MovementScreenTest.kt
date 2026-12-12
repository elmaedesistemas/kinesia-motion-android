//
//  MovementScreenTest.kt
//  KinesiaMotion (Android)
//
//  Created by Deiby Mejia Ruiz on 11/12/26.
//
//  Squat, single-leg squat and lunge on synthetic poses. Same cases as MovementScreenTests.swift.
//

package one.kinesia.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Facing the camera. Leg 400 px (hip 500 → knee 700 → ankle 900). */
private fun front(t: Double, drop: Double = 0.0, inward: Double = 0.0, lean: Double = 0.0, rightHipDrop: Double = 0.0): Pose {
    val hipY = 500 + drop
    val kneeY = 700 + drop / 2
    return Pose(
        points = mapOf(
            Joint.LEFT_SHOULDER to Point(360 + lean, 200 + drop), Joint.RIGHT_SHOULDER to Point(240 + lean, 200 + drop),
            Joint.LEFT_HIP to Point(360.0, hipY), Joint.RIGHT_HIP to Point(240.0, hipY + rightHipDrop),
            Joint.LEFT_KNEE to Point(360 - inward, kneeY), Joint.RIGHT_KNEE to Point(240 + inward, kneeY + rightHipDrop / 2),
            Joint.LEFT_ANKLE to Point(360.0, 900.0), Joint.RIGHT_ANKLE to Point(240.0, 900.0),
        ),
        timestamp = t,
    )
}

/** Side to the camera, left leg forward. [flexion] bends the front knee. */
private fun side(t: Double, flexion: Double = 0.0, lean: Double = 0.0): Pose {
    val a = flexion * PI / 180
    val hip = Point(300.0, 500 + 200 * (1 - cos(a)))
    val knee = Point(hip.x + 200 * sin(a), hip.y + 200 * cos(a))
    val ankle = Point(knee.x, knee.y + 200)
    val l = lean * PI / 180
    val shoulder = Point(hip.x + 200 * sin(l), hip.y - 200 * cos(l))
    return Pose(
        points = mapOf(Joint.LEFT_SHOULDER to shoulder, Joint.LEFT_HIP to hip, Joint.LEFT_KNEE to knee, Joint.LEFT_ANKLE to ankle),
        timestamp = t,
    )
}

/** 20 frames standing, then [count] reps going down to the bottom and back, at 30 FPS. */
private fun run(test: MovementTest, count: Int, pose: (Double, Double) -> Pose): List<MovementTestEvent> {
    val events = mutableListOf<MovementTestEvent>()
    var t = 0.0
    fun feed(k: Double) { events += test.process(pose(t, k)); t += 1.0 / 30 }
    repeat(20) { feed(0.0) }
    repeat(count) {
        for (i in 0..12) feed(i / 12.0)
        repeat(4) { feed(1.0) }
        for (i in 12 downTo 0) feed(i / 12.0)
        repeat(6) { feed(0.0) }
    }
    return events
}

class MovementScreenTest {
    @Test
    fun learnsTheStandingPostureFirst() {
        val test = MovementTest(MovementTestKind.SQUAT)
        val events = (0 until 15).flatMap { test.process(front(it / 30.0)) }
        assertEquals(listOf<MovementTestEvent>(MovementTestEvent.Ready), events)
        assertTrue(test.isReady)
    }

    @Test
    fun deepCleanSquatsScoreHigh() {
        val test = MovementTest(MovementTestKind.SQUAT)
        val events = run(test, 5) { t, k -> front(t, drop = 180 * k) }
        assertEquals(5, test.reps.size)
        assertTrue(test.isFinished)
        val result = (events.last() as MovementTestEvent.Finished).result
        assertEquals(100, result.score.depth)
        assertEquals(100, result.score.alignment)
        assertTrue(result.score.total >= 95)
    }

    @Test
    fun kneesCavingInLowerTheAlignment() {
        val test = MovementTest(MovementTestKind.SQUAT)
        run(test, 5) { t, k -> front(t, drop = 180 * k, inward = 50 * k) }
        assertTrue(test.reps.all { (it.kneeValgus ?: 0.0) > 20 })
        assertEquals(0, test.result.score.alignment)
        assertTrue(test.result.score.total < 80)
    }

    @Test
    fun kneesOutwardAreNotValgus() {
        val test = MovementTest(MovementTestKind.SQUAT)
        run(test, 5) { t, k -> front(t, drop = 180 * k, inward = -30 * k) }
        assertTrue(test.reps.all { (it.kneeValgus ?: 1.0) <= 0 })
        assertEquals(100, test.result.score.alignment)
    }

    @Test
    fun shallowMovementsDoNotCount() {
        val test = MovementTest(MovementTestKind.SQUAT)
        run(test, 5) { t, k -> front(t, drop = 20 * k) }
        assertTrue(test.reps.isEmpty())
    }

    @Test
    fun trunkLeaningSidewaysLowersTheTrunkScore() {
        val test = MovementTest(MovementTestKind.SQUAT)
        run(test, 5) { t, k -> front(t, drop = 180 * k, lean = 120 * k) }
        assertTrue(test.result.score.trunk < 50)
    }

    @Test
    fun singleLegSquatSeesThePelvisDrop() {
        val test = MovementTest(MovementTestKind.SINGLE_LEG_SQUAT, BodySide.LEFT)
        run(test, 5) { t, k -> front(t, drop = 100 * k, rightHipDrop = 30 * k) }
        assertEquals(5, test.reps.size)
        assertTrue(test.reps.all { (it.pelvicDrop ?: 0.0) > 10 })
        assertTrue((test.result.score.pelvis ?: 100) < 30)
    }

    @Test
    fun deepUprightLungeScoresHigh() {
        val test = MovementTest(MovementTestKind.LUNGE, BodySide.LEFT)
        run(test, 5) { t, k -> side(t, flexion = 95 * k) }
        val score = test.result.score
        assertEquals(5, test.reps.size)
        assertEquals(100, score.depth)
        assertNull(score.alignment)
        assertNull(score.pelvis)
        assertTrue(score.total >= 95)
    }

    @Test
    fun lungeLeaningForwardLowersTheTrunkScore() {
        val test = MovementTest(MovementTestKind.LUNGE, BodySide.LEFT)
        run(test, 5) { t, k -> side(t, flexion = 95 * k, lean = 40 * k) }
        assertEquals(0, test.result.score.trunk)
    }

    @Test
    fun scoringIsLinearBetweenTheMarks() {
        assertTrue(abs(MovementScoring.points(0.25, 0.4, 0.1) - 50) < 0.001)
        assertTrue(abs(MovementScoring.points(12.5, 5.0, 20.0) - 50) < 0.001)
        assertEquals(0.0, MovementScoring.points(30.0, 5.0, 20.0))
    }

    @Test
    fun overallAveragesTheTestsAndTheSides() {
        fun result(kind: MovementTestKind, side: BodySide?, total: Int) =
            MovementTestResult(kind, side, emptyList(), ScreenScore(total, null, null, total, total))
        val results = listOf(
            result(MovementTestKind.SQUAT, null, 90),
            result(MovementTestKind.SINGLE_LEG_SQUAT, BodySide.LEFT, 80),
            result(MovementTestKind.SINGLE_LEG_SQUAT, BodySide.RIGHT, 60),
            result(MovementTestKind.LUNGE, BodySide.LEFT, 70),
            result(MovementTestKind.LUNGE, BodySide.RIGHT, 70),
        )
        assertEquals(77, MovementScoring.overall(results))
        assertEquals(20, MovementScoring.sideGap(results, MovementTestKind.SINGLE_LEG_SQUAT))
        assertNull(MovementScoring.sideGap(results, MovementTestKind.SQUAT))
        assertNull(MovementScoring.overall(emptyList()))
    }
}
