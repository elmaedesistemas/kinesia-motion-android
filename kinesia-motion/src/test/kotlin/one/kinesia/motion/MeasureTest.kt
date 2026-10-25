package one.kinesia.motion

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeasureTest {
    private val elbowFlexion: Measure = Measure.Flexion("shoulder", "elbow", "wrist")
    private val upperArm: Measure = Measure.FromVertical("shoulder", "elbow")

    @Test fun flexionMatchesTheBuiltAngle() {
        for (angle in listOf(0.0, 45.0, 90.0, 130.0)) {
            assertTrue(isClose(elbowFlexion.value(elbowPose(angle), BodySide.RIGHT), angle), "$angle")
        }
    }

    @Test fun fromVerticalReadsArmPosition() {
        assertTrue(isClose(upperArm.value(elbowPose(0.0, upperArm = 0.0), BodySide.RIGHT), 0.0))
        assertTrue(isClose(upperArm.value(elbowPose(0.0, upperArm = 90.0), BodySide.RIGHT), 90.0))
    }

    @Test fun wrongSideHasNoValue() {
        // The pose only has a right arm: asking for the left must say "I don't know".
        assertNull(elbowFlexion.value(elbowPose(90.0), BodySide.LEFT))
    }

    @Test fun listsTheJointsItNeeds() {
        assertEquals(listOf(Joint.RIGHT_SHOULDER, Joint.RIGHT_ELBOW, Joint.RIGHT_WRIST), elbowFlexion.joints(BodySide.RIGHT))
        assertEquals(
            listOf(Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER),
            Measure.Tilt("shoulder", "opposite.shoulder").joints(BodySide.LEFT),
        )
    }

    @Test fun encodesWithReadableLabels() {
        val text = Json.encodeToString(Measure.serializer(), elbowFlexion)
        assertEquals(elbowFlexion, Json.decodeFromString(Measure.serializer(), text))
        assertTrue(text.contains(""""vertex":"elbow""""), text)
        assertEquals("""{"flexion":{"a":"shoulder","vertex":"elbow","b":"wrist"}}""", text)
    }
}
