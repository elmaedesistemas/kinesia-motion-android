package one.kinesia.motion

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FormRuleTest {
    private val upperArmStill = FormRule(
        FormFeedback.KEEP_UPPER_ARM_STILL,
        Measure.FromVertical("shoulder", "elbow"),
        0.0..30.0,
    )

    @Test fun armByTheSideIsFine() {
        assertEquals(false, upperArmStill.isBroken(elbowPose(90.0, upperArm = 10.0), BodySide.RIGHT))
    }

    @Test fun swingingTheArmBreaksTheRule() {
        assertEquals(true, upperArmStill.isBroken(elbowPose(90.0, upperArm = 60.0), BodySide.RIGHT))
    }

    @Test fun invisibleJointsAreNotJudged() {
        assertNull(upperArmStill.isBroken(elbowPose(90.0), BodySide.LEFT))
    }
}

class ExerciseDefinitionTest {
    private val sample = ExerciseDefinition(
        id = "test.elbow",
        region = BodyRegion.ELBOW,
        view = CameraView.SIDE,
        kind = ExerciseDefinition.Kind.Reps(low = 30.0, high = 90.0),
        primary = Measure.Flexion("shoulder", "elbow", "wrist"),
        rules = listOf(
            FormRule(FormFeedback.KEEP_UPPER_ARM_STILL, Measure.FromVertical("shoulder", "elbow"), 0.0..30.0),
        ),
        defaultTarget = 120.0,
    )

    @Test fun roundTripsThroughJSON() {
        val text = Json.encodeToString(ExerciseDefinition.serializer(), sample)
        assertEquals(sample, Json.decodeFromString(ExerciseDefinition.serializer(), text))
    }

    @Test fun jsonIsReadable() {
        val text = Json.encodeToString(ExerciseDefinition.serializer(), sample)
        assertTrue(text.contains(""""reps":{"""), text)
        assertTrue(text.contains(""""allowed":[0,30]"""), text)
        assertTrue(text.contains(""""feedback":"keepUpperArmStill""""), text)
        assertTrue(text.contains(""""defaultTarget":120"""), text)
    }
}
