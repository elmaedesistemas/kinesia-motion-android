//
//  RepMotionTest.kt
//  KinesiaMotion
//
//  Created by Deiby Mejia Ruiz on 19/12/26.
//
//  The session keeps the best clean rep as body points, and the motion survives a JSON round trip.
//  Same cases as RepMotionTests.swift.
//

package one.kinesia.motion

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun makeSession() = MotionSession(ExerciseLibrary.elbowFlexion, BodySide.RIGHT, smoothing = 1.0)

class RepMotionTest {
    @Test fun keepsTheRepWithTheHighestPeak() = runTest {
        val session = makeSession()
        session.run(RecordedPoseProvider(oneRep(120.0) + oneRep(140.0, startingAt = 2.0) + oneRep(100.0, startingAt = 4.0)))

        val motion = assertNotNull(session.bestMotion)
        assertEquals(140.0, motion.peak)
        assertEquals(RepMotion.Space.IMAGE, motion.space)
        assertEquals(0.0, motion.times.first())
        assertEquals(motion.times.size, motion.points.size)
        assertEquals(140.0, motion.values.filterNotNull().max())
        assertTrue(motion.duration < 1.5)
    }

    @Test fun imagePointsAreInImageHeightsWithYUp() = runTest {
        val session = makeSession()
        session.run(RecordedPoseProvider(oneRep(90.0).map { it.copy(imageSize = Size(500.0, 1000.0)) }))

        val motion = assertNotNull(session.bestMotion)
        val elbow = assertNotNull(motion.point(Joint.RIGHT_ELBOW, 0))
        assertTrue(abs(elbow.y - -0.1) < 1e-9)
        assertNull(motion.point(Joint.LEFT_KNEE, 0))
    }

    @Test fun worldPointsAreKeptInMeters() = runTest {
        val session = makeSession()
        val world = mapOf(Joint.RIGHT_SHOULDER to Point3(0.1, 1.4, 0.02), Joint.RIGHT_ELBOW to Point3(0.12, 1.15, 0.03))
        session.run(RecordedPoseProvider(oneRep(90.0).map { it.copy(world = world) }))

        val motion = assertNotNull(session.bestMotion)
        assertEquals(RepMotion.Space.WORLD, motion.space)
        assertEquals(Point3(0.1, 1.4, 0.02), motion.point(Joint.RIGHT_SHOULDER, 0))
    }

    @Test fun switchedOffOrResetLeavesNothing() = runTest {
        val session = makeSession()
        session.recordsMotion = false
        session.run(RecordedPoseProvider(oneRep(120.0)))
        assertNull(session.bestMotion)

        session.recordsMotion = true
        session.run(RecordedPoseProvider(oneRep(120.0, startingAt = 2.0)))
        assertNotNull(session.bestMotion)
        session.reset()
        assertNull(session.bestMotion)
    }

    @Test fun roundTripsThroughJSON() = runTest {
        val session = makeSession()
        session.run(RecordedPoseProvider(oneRep(120.0)))
        val motion = assertNotNull(session.bestMotion)

        val json = motion.encoded()
        val root = Json.parseToJsonElement(json).jsonObject
        assertEquals("image", root.getValue("space").jsonPrimitive.content)
        assertEquals("nose", root.getValue("joints").jsonArray.first().jsonPrimitive.content)
        assertEquals("rightShoulder", root.getValue("joints").jsonArray[5].jsonPrimitive.content)
        assertEquals(motion, RepMotion.decode(json))
    }

    @Test fun readsAFileWithJointsInAnotherOrder() {
        val json = """{"version":1,"space":"world","peak":90,"joints":["rightElbow","nose"],"t":[0],"value":[null],"points":[[1,2,3,4,5,6]]}"""
        val motion = RepMotion.decode(json)
        assertEquals(Point3(1.0, 2.0, 3.0), motion.point(Joint.RIGHT_ELBOW, 0))
        assertEquals(Point3(4.0, 5.0, 6.0), motion.point(Joint.NOSE, 0))
        assertNull(motion.point(Joint.LEFT_HIP, 0))
    }
}
