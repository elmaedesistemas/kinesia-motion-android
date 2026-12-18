//
// FootTest.kt
// KinesiaMotion
//
// Created by Deiby Mejia Ruiz on 17/12/26.
//
// Ankle inversion and eversion lying down, and what goes around RTMPose to find the toes.
// The same cases as FootTests.swift in the iOS SDK.
//

package one.kinesia.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Lying face up, seen from the feet: knees level behind the feet, each forefoot (small toe to big
 * toe, the big toe toward the middle) turned by [inversion] degrees, big toe up when positive.
 * [roll] turns the whole picture, as a phone held crooked.
 */
fun solesPose(inversion: Double, roll: Double = 0.0, time: Double = 0.0): Pose {
    val points = mutableMapOf<Joint, Point>()
    val a = inversion * PI / 180
    for (side in BodySide.entries) {
        // Seen from the feet, the patient's right is on the image's left.
        val x = if (side == BodySide.RIGHT) -80.0 else 80.0
        val medial = if (side == BodySide.RIGHT) 1.0 else -1.0
        points[Joint.knee(side)] = Point(x * 0.8, 300.0)
        points[Joint.ankle(side)] = Point(x, 470.0)
        points[Joint.heel(side)] = Point(x, 500.0)
        val dx = 22 * cos(a) * medial
        val dy = -22 * sin(a)
        points[Joint.bigToe(side)] = Point(x + dx, 440.0 + dy)
        points[Joint.smallToe(side)] = Point(x - dx, 440.0 - dy)
    }
    val r = roll * PI / 180
    val turned = points.mapValues { (_, p) -> Point(p.x * cos(r) - p.y * sin(r), p.x * sin(r) + p.y * cos(r)) }
    return Pose(turned, time)
}

class FootTest {
    @Test fun inversionReadsTheForefootAgainstTheKnees() {
        for (angle in listOf(0.0, 12.0, 35.0, -10.0)) {
            for (side in BodySide.entries) {
                for (roll in listOf(0.0, 15.0, -20.0)) {
                    val pose = solesPose(angle, roll)
                    assertTrue(isClose(ExerciseLibrary.ankleInversionLying.primary.value(pose, side), angle))
                    assertTrue(isClose(ExerciseLibrary.ankleEversionLying.primary.value(pose, side), -angle))
                }
            }
        }
    }

    @Test fun inversionCountsReps() {
        val session = MotionSession(ExerciseLibrary.ankleInversionLying, BodySide.LEFT)
        val trip = List(12) { 0.0 } + List(20) { 30.0 } + List(12) { 0.0 }
        (trip + trip).forEachIndexed { index, value -> session.process(solesPose(value, time = index / 24.0)) }
        assertEquals(2, session.snapshot.value.repCount)
        assertTrue(abs(session.snapshot.value.best - 30) < 0.5)
    }

    @Test fun needsBothToesAndKnees() {
        var pose = solesPose(20.0).with(Joint.RIGHT_SMALL_TOE, null)
        assertNull(ExerciseLibrary.ankleInversionLying.primary.value(pose, BodySide.RIGHT))
        assertNotNull(ExerciseLibrary.ankleInversionLying.primary.value(pose, BodySide.LEFT))
        pose = pose.with(Joint.RIGHT_KNEE, null)
        assertNull(ExerciseLibrary.ankleInversionLying.primary.value(pose, BodySide.LEFT))
    }

    @Test fun onlyTheForefootExercisesNeedTheFootDetector() {
        assertEquals(
            listOf("ankle.inversion.lying", "ankle.eversion.lying"),
            ExerciseLibrary.all.filter { it.needsFootDetector }.map { it.id },
        )
    }

    @Test fun readsAHandWrittenInversion() {
        val json = """[{"id":"ankle.inversion.lying","region":"ankle","view":"front","kind":{"reps":{"low":5,"high":12}},"primary":{"lift":{"from":"smallToe","to":"bigToe","level":"knee","levelTo":"opposite.knee"}},"rules":[],"defaultTarget":35}]"""
        assertEquals(ExerciseLibrary.ankleInversionLying, ExerciseLibrary.decode(json).first())
    }

    @Test fun cropHasTheInputsShape() {
        val wide = RTMPoseFoot.Crop(RTMPoseFoot.Box(0.0, 0.0, 400.0, 100.0))
        assertTrue(abs(wide.rect.width - 500) < 0.001)
        assertTrue(abs(wide.rect.height - 500 / 0.75) < 0.001)
        assertTrue(abs(wide.rect.midX - 200) < 0.001 && abs(wide.rect.midY - 50) < 0.001)
        val tall = RTMPoseFoot.Crop(RTMPoseFoot.Box(10.0, 10.0, 60.0, 400.0), padding = 1.0)
        assertTrue(abs(tall.rect.width - 300) < 0.001 && abs(tall.rect.height - 400) < 0.001)
        assertEquals(Point(tall.rect.x, tall.rect.y), tall.imagePoint(0.0, 0.0))
        val corner = tall.imagePoint(192.0, 256.0)
        assertTrue(abs(corner.x - (tall.rect.x + tall.rect.width)) < 0.001)
        assertTrue(abs(corner.y - (tall.rect.y + tall.rect.height)) < 0.001)
    }

    @Test fun decodesTheStrongestBins() {
        val x = FloatArray(26 * 384)
        val y = FloatArray(26 * 512)
        x[21 * 384 + 100] = 0.9f
        y[21 * 512 + 301] = 0.6f
        val points = RTMPoseFoot.decode(x, y)
        assertEquals(26, points.size)
        assertEquals(RTMPoseFoot.Keypoint(50.0, 150.5, 0.6f.toDouble()), points[21])
        assertTrue(RTMPoseFoot.decode(floatArrayOf(1f, 2f), floatArrayOf(3f)).isEmpty())
    }

    @Test fun addsOnlySureToesOnTheRightFoot() {
        val crop = RTMPoseFoot.Crop(RTMPoseFoot.Box(0.0, 0.0, 192.0, 256.0), padding = 1.0)
        val keypoints = MutableList(26) { RTMPoseFoot.Keypoint(0.0, 0.0, 0.0) }
        keypoints[20] = RTMPoseFoot.Keypoint(10.0, 20.0, 0.8) // left big toe
        keypoints[23] = RTMPoseFoot.Keypoint(30.0, 40.0, 0.1) // right small toe, unsure
        val pose = RTMPoseFoot.adding(keypoints, crop, standingPose())
        assertEquals(Point(10.0, 20.0), pose[Joint.LEFT_BIG_TOE])
        assertEquals(0.8, pose.confidence[Joint.LEFT_BIG_TOE])
        assertNull(pose[Joint.RIGHT_SMALL_TOE])
        assertNotNull(pose[Joint.LEFT_KNEE])
        val mirrored = RTMPoseFoot.adding(keypoints, crop, standingPose(), mirrored = true)
        assertEquals(Point(10.0, 20.0), mirrored[Joint.RIGHT_BIG_TOE])
        assertNull(mirrored[Joint.LEFT_BIG_TOE])
    }

    @Test fun legBoxCoversTheLowerLegs() {
        val box = assertNotNull(RTMPoseFoot.legBox(standingPose()))
        for (joint in listOf(Joint.LEFT_KNEE, Joint.RIGHT_KNEE, Joint.LEFT_TOE, Joint.RIGHT_HEEL)) {
            assertTrue(box.contains(standingPose()[joint]!!))
        }
        val pose = standingPose().with(Joint.LEFT_KNEE, null).with(Joint.RIGHT_KNEE, null)
        assertNull(RTMPoseFoot.legBox(pose))
    }
}
