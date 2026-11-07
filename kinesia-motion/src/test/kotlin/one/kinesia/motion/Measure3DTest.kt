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
 * A right arm with an exact elbow flexion, the upper arm hanging down, and the whole body
 * turned [turn] degrees away from the camera (around the vertical axis).
 * The pose has its 2D points (the image the camera would see) and its 3D points.
 */
private fun turnedElbow(flexion: Double, turn: Double): Pose {
    val r = PI / 180
    val shoulder = Point3(0.0, 0.0, 0.0)
    val elbow = Point3(0.0, -0.3, 0.0)
    // Forearm in the arm's own plane, then the plane turned around y.
    val wrist = Point3(
        elbow.x + 0.25 * sin(flexion * r) * cos(turn * r),
        elbow.y - 0.25 * cos(flexion * r),
        elbow.z - 0.25 * sin(flexion * r) * sin(turn * r),
    )
    // What the camera sees: drop depth, y grows downward, in "pixels".
    fun image(p: Point3) = Point(p.x * 1000, -p.y * 1000)

    return Pose(
        points = mapOf(Joint.RIGHT_SHOULDER to image(shoulder), Joint.RIGHT_ELBOW to image(elbow), Joint.RIGHT_WRIST to image(wrist)),
        timestamp = 0.0,
        world = mapOf(Joint.RIGHT_SHOULDER to shoulder, Joint.RIGHT_ELBOW to elbow, Joint.RIGHT_WRIST to wrist),
    )
}

class Measure3DTest {
    private val elbow = Measure.Flexion("shoulder", "elbow", "wrist")
    private val origin = Point3(0.0, 0.0, 0.0)

    @Test fun geometry3DAngles() {
        assertTrue(isClose(Geometry3D.angle(origin, Point3(1.0, 0.0, 0.0), Point3(0.0, 0.0, 1.0)), 90.0))
        assertTrue(isClose(Geometry3D.angle(origin, Point3(-1.0, 0.0, 0.0), Point3(1.0, 0.0, 0.0)), 180.0))
        assertNull(Geometry3D.angle(origin, origin, Point3(1.0, 0.0, 0.0)))
    }

    @Test fun geometry3DFromVerticalUsesYUp() {
        assertTrue(isClose(Geometry3D.fromVertical(origin, Point3(0.0, -1.0, 0.0)), 0.0))
        assertTrue(isClose(Geometry3D.fromVertical(origin, Point3(0.0, 0.0, 1.0)), 90.0))
        assertTrue(isClose(Geometry3D.fromVertical(origin, Point3(1.0, 0.0, 0.0)), 90.0))
        assertTrue(isClose(Geometry3D.fromVertical(origin, Point3(0.0, 1.0, 0.0)), 180.0))
    }

    @Test fun geometry3DTiltIgnoresDepth() {
        assertTrue(isClose(Geometry3D.tilt(origin, Point3(1.0, 0.0, 1.0)), 0.0))
        assertTrue(isClose(Geometry3D.tilt(origin, Point3(0.0, 1.0, 1.0)), 45.0))
        assertTrue(isClose(Geometry3D.tilt(origin, Point3(0.0, 1.0, 0.0)), 90.0))
    }

    @Test fun turnedPatientReadsWrongIn2DAndRightIn3D() {
        val pose = turnedElbow(flexion = 120.0, turn = 50.0)
        val image = assertNotNull(elbow.imageValue(pose, BodySide.RIGHT))
        val world = assertNotNull(elbow.worldValue(pose, BodySide.RIGHT))

        assertTrue(abs(image - 120) > 5, "the camera sees a foreshortened forearm")
        assertTrue(isClose(world, 120.0))
    }

    @Test fun squarePatientReadsTheSameInBothSpaces() {
        val pose = turnedElbow(flexion = 120.0, turn = 0.0)
        assertTrue(isClose(elbow.imageValue(pose, BodySide.RIGHT), 120.0))
        assertTrue(isClose(elbow.worldValue(pose, BodySide.RIGHT), 120.0))
    }

    @Test fun valuePrefers3DAndFallsBackToTheImage() {
        val pose = turnedElbow(flexion = 120.0, turn = 50.0)
        assertEquals(elbow.worldValue(pose, BodySide.RIGHT), elbow.value(pose, BodySide.RIGHT))
        assertEquals(elbow.imageValue(pose, BodySide.RIGHT), elbow.value(pose.imageOnly, BodySide.RIGHT))

        // One joint missing in 3D: the whole measure uses the image.
        val partial = pose.copy(world = pose.world - Joint.RIGHT_WRIST)
        assertEquals(elbow.imageValue(pose, BodySide.RIGHT), elbow.value(partial, BodySide.RIGHT))
    }

    @Test fun forcedSpaceDoesNotFallBack() {
        val pose = turnedElbow(flexion = 120.0, turn = 50.0).imageOnly
        assertNull(elbow.value(pose, BodySide.RIGHT, MeasureSpace.WORLD))
        assertNotNull(elbow.value(pose, BodySide.RIGHT, MeasureSpace.IMAGE))
    }

    @Test fun engineMeasuresInTheChosenSpace() {
        val pose = turnedElbow(flexion = 120.0, turn = 50.0)
        fun firstValue(space: MeasureSpace?, input: Pose = pose): Double? {
            val engine = RepEngine(ExerciseLibrary.elbowFlexion, BodySide.RIGHT)
            engine.space = space
            engine.process(input)
            return engine.value
        }
        assertEquals(elbow.imageValue(pose, BodySide.RIGHT), firstValue(MeasureSpace.IMAGE))
        assertEquals(elbow.worldValue(pose, BodySide.RIGHT), firstValue(MeasureSpace.WORLD))
        assertEquals(elbow.worldValue(pose, BodySide.RIGHT), firstValue(null))
        // 3D forced but the pose has none: nothing is measured.
        assertNull(firstValue(MeasureSpace.WORLD, pose.imageOnly))
    }

    @Test fun sessionPassesItsSpaceToTheEngine() {
        val pose = turnedElbow(flexion = 120.0, turn = 50.0)
        val session = MotionSession(ExerciseLibrary.elbowFlexion, BodySide.RIGHT, space = MeasureSpace.IMAGE)
        session.process(pose)
        assertEquals(elbow.imageValue(pose, BodySide.RIGHT), session.snapshot.value.value)

        session.space = MeasureSpace.WORLD
        session.reset()
        session.process(pose)
        assertEquals(elbow.worldValue(pose, BodySide.RIGHT), session.snapshot.value.value)
    }
}
