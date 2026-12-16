package one.kinesia.motion

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BlazePoseTest {
    private val size = Size(400.0, 800.0)

    /** 33 landmarks at the image center, with the given ones moved. */
    private fun landmarks(
        vararg moved: Pair<Int, BlazePose.Landmark>,
        confidence: Double? = 0.9,
    ): List<BlazePose.Landmark> {
        val list = MutableList(33) { BlazePose.Landmark(0.5, 0.5, confidence) }
        moved.forEach { (index, landmark) -> list[index] = landmark }
        return list
    }

    @Test fun normalizedPointsBecomePixels() {
        val pose = BlazePose.pose(landmarks(11 to BlazePose.Landmark(0.25, 0.1, 0.8)), size, timestamp = 1.5)

        assertEquals(Point(100.0, 80.0), pose[Joint.LEFT_SHOULDER])
        assertTrue(isClose(pose.confidence[Joint.LEFT_SHOULDER], 0.8))
        assertEquals(size, pose.imageSize)
        assertEquals(1.5, pose.timestamp)
    }

    @Test fun neckAndRootAreMidpoints() {
        val pose = BlazePose.pose(
            landmarks(
                11 to BlazePose.Landmark(0.6, 0.2, 0.9), 12 to BlazePose.Landmark(0.4, 0.2, 0.7),
                23 to BlazePose.Landmark(0.55, 0.5), 24 to BlazePose.Landmark(0.45, 0.5),
            ),
            size, timestamp = 0.0,
        )
        assertEquals(Point(200.0, 160.0), pose[Joint.NECK])
        assertTrue(isClose(pose.confidence[Joint.NECK], 0.7))
        assertEquals(Point(200.0, 400.0), pose[Joint.ROOT])
        // A hip without confidence leaves the root's confidence unknown.
        assertNull(pose.confidence[Joint.ROOT])
    }

    @Test fun lowConfidenceIsLeftOut() {
        val pose = BlazePose.pose(landmarks(13 to BlazePose.Landmark(0.3, 0.3, 0.2)), size, timestamp = 0.0)
        assertNull(pose[Joint.LEFT_ELBOW])
        assertTrue(pose[Joint.RIGHT_ELBOW] != null)
    }

    @Test fun mirroredImageSwapsSides() {
        val pose = BlazePose.pose(landmarks(15 to BlazePose.Landmark(0.9, 0.5)), size, timestamp = 0.0, mirrored = true)
        // The detector's "left wrist" in a mirror image is the patient's right wrist, same pixel.
        assertEquals(Point(360.0, 400.0), pose[Joint.RIGHT_WRIST])
    }

    @Test fun feetComeFromHeelAndFootIndex() {
        val marks = landmarks(29 to BlazePose.Landmark(0.1, 0.9), 31 to BlazePose.Landmark(0.2, 0.9))
        val pose = BlazePose.pose(marks, size, timestamp = 0.0)
        assertEquals(Point(40.0, 720.0), pose[Joint.LEFT_HEEL])
        assertEquals(Point(80.0, 720.0), pose[Joint.LEFT_TOE])
        val mirror = BlazePose.pose(marks, size, timestamp = 0.0, mirrored = true)
        assertEquals(Point(80.0, 720.0), mirror[Joint.RIGHT_TOE])
    }

    @Test fun nobodyInViewIsAnEmptyPose() {
        val pose = BlazePose.pose(emptyList(), size, timestamp = 0.0)
        assertTrue(pose.points.isEmpty())
    }

    @Test fun feedsTheLibrary() {
        // Right arm hanging, elbow bent 90° forward: elbow flexion reads 90.
        val pose = BlazePose.pose(
            landmarks(
                12 to BlazePose.Landmark(0.5, 0.25), 14 to BlazePose.Landmark(0.5, 0.375),
                16 to BlazePose.Landmark(0.75, 0.375),
            ),
            size, timestamp = 0.0,
        )
        assertTrue(isClose(ExerciseLibrary.elbowFlexion.primary.value(pose, BodySide.RIGHT), 90.0))
    }

    @Test fun worldLandmarksBecomeYUpPointsForKeptJoints() {
        val world = MutableList(33) { BlazePose.WorldLandmark(0.0, 0.0, 0.0) }
        world[11] = BlazePose.WorldLandmark(0.2, -0.5, 0.1)   // left shoulder, above the hips
        world[12] = BlazePose.WorldLandmark(-0.2, -0.5, 0.1)
        world[13] = BlazePose.WorldLandmark(0.3, -0.2, 0.0)   // left elbow, dropped in 2D
        val pose = BlazePose.pose(
            landmarks(13 to BlazePose.Landmark(0.5, 0.5, 0.1)),
            size, timestamp = 0.0, worldLandmarks = world,
        )

        assertEquals(Point3(0.2, 0.5, -0.1), pose.world[Joint.LEFT_SHOULDER])
        assertEquals(Point3(0.0, 0.5, -0.1), pose.world[Joint.NECK])
        assertNull(pose.world[Joint.LEFT_ELBOW])
    }

    @Test fun withoutWorldLandmarksThePoseIs2D() {
        assertTrue(BlazePose.pose(landmarks(), size, timestamp = 0.0).world.isEmpty())
    }
}
