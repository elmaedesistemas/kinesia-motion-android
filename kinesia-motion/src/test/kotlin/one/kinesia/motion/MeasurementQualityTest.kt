package one.kinesia.motion

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [standingPose] moved into positive image coordinates. */
private fun placedPose(shoulderHalfWidth: Double? = null, imageSize: Size? = Size(480.0, 900.0)): Pose {
    var pose = standingPose()
    if (shoulderHalfWidth != null) {
        pose = pose
            .with(Joint.LEFT_SHOULDER, Point(shoulderHalfWidth, 0.0))
            .with(Joint.RIGHT_SHOULDER, Point(-shoulderHalfWidth, 0.0))
    }
    return pose.copy(
        points = pose.points.mapValues { Point(it.value.x + 300, it.value.y + 100) },
        imageSize = imageSize,
    )
}

class SetupCheckTest {
    private val check = SetupCheck()

    @Test fun goodPlacementHasNoIssues() {
        assertTrue(check.issues(placedPose(), ExerciseLibrary.elbowFlexion, BodySide.RIGHT).isEmpty())
    }

    @Test fun facingTheCameraOnASideExercise() {
        val pose = placedPose(shoulderHalfWidth = 110.0)
        assertEquals(setOf(SetupIssue.TURN_SIDEWAYS), check.issues(pose, ExerciseLibrary.elbowFlexion, BodySide.RIGHT))
        assertTrue(check.issues(pose, ExerciseLibrary.shoulderAbduction, BodySide.RIGHT).isEmpty())
    }

    @Test fun sidewaysOnAFrontExercise() {
        val pose = placedPose(shoulderHalfWidth = 10.0)
        assertTrue(SetupIssue.FACE_CAMERA in check.issues(pose, ExerciseLibrary.shoulderAbduction, BodySide.RIGHT))
        assertFalse(SetupIssue.TURN_SIDEWAYS in check.issues(pose, ExerciseLibrary.elbowFlexion, BodySide.RIGHT))
    }

    @Test fun farShoulderHiddenIsNotJudged() {
        val pose = placedPose(shoulderHalfWidth = 110.0).with(Joint.LEFT_SHOULDER, null)
        assertTrue(check.issues(pose, ExerciseLibrary.elbowFlexion, BodySide.RIGHT).isEmpty())
    }

    @Test fun tooFarAway() {
        val pose = placedPose(imageSize = Size(4000.0, 4000.0))
        assertTrue(SetupIssue.MOVE_CLOSER in check.issues(pose, ExerciseLibrary.elbowFlexion, BodySide.RIGHT))
    }

    /** Seen on device (9/12/26): "step back" with the whole arm in view, the hips at the bottom edge. */
    @Test fun aFormRuleJointAtTheEdgeIsNotAFramingIssue() {
        // The hips sit at y = 400, inside the bottom margin of a 405 px tall image; the arm is well inside.
        val pose = placedPose(imageSize = Size(480.0, 405.0))
        assertFalse(SetupIssue.STEP_BACK in check.issues(pose, ExerciseLibrary.shoulderFlexion, BodySide.RIGHT))
    }

    @Test fun jointAtTheEdge() {
        // The right wrist sits at y = 380, inside the bottom margin of a 385 px tall image.
        val pose = placedPose(imageSize = Size(480.0, 385.0))
        assertTrue(SetupIssue.STEP_BACK in check.issues(pose, ExerciseLibrary.elbowFlexion, BodySide.RIGHT))
    }

    @Test fun noImageSizeSkipsDistance() {
        val pose = placedPose(imageSize = null)
        assertTrue(check.issues(pose, ExerciseLibrary.elbowFlexion, BodySide.RIGHT).isEmpty())
    }

    @Test fun exerciseJointsIncludeTheRules() {
        assertEquals(
            listOf(Joint.LEFT_HIP, Joint.LEFT_KNEE, Joint.LEFT_ANKLE, Joint.LEFT_SHOULDER),
            ExerciseLibrary.kneeFlexionStanding.joints(BodySide.LEFT),
        )
    }
}

class RepMetricsTest {
    private fun makeEngine() = RepEngine(ExerciseLibrary.elbowFlexion, BodySide.RIGHT).also { it.smoothing = 1.0 }

    @Test fun timingAndVelocity() {
        val engine = makeEngine()
        oneRep(130.0).forEach { engine.process(it) }
        val rep = engine.reps.first()

        // Leaves rest at 40° (frame 4), peaks at frame 13, back to rest at frame 23
        // (the 30° frame reads a hair under 30 in floating point).
        assertTrue(abs(rep.riseDuration - 9.0 / 24) < 0.001, "${rep.riseDuration}")
        assertTrue(abs(rep.duration - 19.0 / 24) < 0.001, "${rep.duration}")
        assertTrue(abs(rep.returnDuration - 10.0 / 24) < 0.001, "${rep.returnDuration}")
        // 10° per frame at 24 FPS.
        assertTrue(abs(rep.peakVelocity - 240) < 0.5, "${rep.peakVelocity}")
        assertNull(rep.confidence)
    }

    @Test fun confidenceIsTheWeakestMeasuredJoint() {
        val engine = makeEngine()
        oneRep(130.0)
            .map {
                it.copy(confidence = mapOf(
                    Joint.RIGHT_SHOULDER to 0.9, Joint.RIGHT_ELBOW to 0.6, Joint.RIGHT_WRIST to 0.8, Joint.RIGHT_HIP to 0.1,
                ))
            }
            .forEach { engine.process(it) }

        assertTrue(isClose(engine.confidence, 0.6))
        assertTrue(isClose(engine.reps.first().confidence, 0.6))
    }

    @Test fun peakSpreadMeasuresConsistency() {
        val engine = makeEngine()
        (oneRep(120.0) + oneRep(125.0, startingAt = 2.0) + oneRep(130.0, startingAt = 4.0))
            .forEach { engine.process(it) }

        assertTrue(isClose(engine.reps.peakSpread, 5.0))
        assertNull(engine.reps.take(1).peakSpread)
    }
}

class MotionSessionSetupTest {
    @Test fun setupIssuesAreDebounced() {
        val session = MotionSession(ExerciseLibrary.elbowFlexion, BodySide.RIGHT, smoothing = 1.0)
        val facing = placedPose(shoulderHalfWidth = 110.0)
        val turnSideways = MotionEvent.SetupChanged(setOf(SetupIssue.TURN_SIDEWAYS))

        val early = (0 until 11).flatMap { session.process(facing) }
        assertFalse(turnSideways in early)
        assertTrue(session.snapshot.value.setupIssues.isEmpty())

        assertTrue(turnSideways in session.process(facing))
        assertEquals(setOf(SetupIssue.TURN_SIDEWAYS), session.snapshot.value.setupIssues)

        // Turning sideways clears it after the same delay.
        val cleared = (0 until 12).flatMap { session.process(placedPose()) }
        assertTrue(MotionEvent.SetupChanged(emptySet()) in cleared)
        assertTrue(session.snapshot.value.setupIssues.isEmpty())
    }

    @Test fun snapshotCarriesConfidence() {
        val session = MotionSession(ExerciseLibrary.elbowFlexion, BodySide.RIGHT, smoothing = 1.0)
        val pose = elbowPose(50.0).copy(
            confidence = mapOf(Joint.RIGHT_SHOULDER to 0.7, Joint.RIGHT_ELBOW to 0.9, Joint.RIGHT_WRIST to 0.4),
        )
        session.process(pose)
        assertTrue(isClose(session.snapshot.value.confidence, 0.4))
    }
}
