package one.kinesia.motion

import kotlinx.serialization.SerializationException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExerciseLibraryTest {
    @Test fun idsAreUnique() {
        val ids = ExerciseLibrary.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test fun matchesTheIOSCatalog() {
        assertEquals(
            listOf(
                "elbow.flexion", "knee.flexion.standing", "shoulder.flexion", "shoulder.abduction",
                "hip.flexion.standing", "hip.abduction.standing", "ankle.dorsiflexion.lunge", "neck.lateralFlexion",
            ),
            ExerciseLibrary.all.map { it.id },
        )
    }

    @Test fun findsByIdAndRegion() {
        assertEquals(ExerciseLibrary.elbowFlexion, ExerciseLibrary.definition("elbow.flexion"))
        assertNull(ExerciseLibrary.definition("nope"))
        assertEquals(listOf("knee.flexion.standing"), ExerciseLibrary.definitions(BodyRegion.KNEE).map { it.id })
    }

    @Test fun libraryRoundTripsThroughJSON() {
        val text = ExerciseLibrary.encode(ExerciseLibrary.all)
        assertEquals(ExerciseLibrary.all, ExerciseLibrary.decode(text))
    }

    @Test fun readsAHandWrittenExercise() {
        val json = """
        [{
          "id": "elbow.flexion", "region": "elbow", "view": "side",
          "kind": { "reps": { "low": 30, "high": 90 } },
          "primary": { "flexion": { "a": "shoulder", "vertex": "elbow", "b": "wrist" } },
          "rules": [{
            "feedback": "keepUpperArmStill",
            "measure": { "fromVertical": { "from": "shoulder", "to": "elbow" } },
            "allowed": [0, 30]
          }],
          "defaultTarget": 120
        }]
        """
        assertEquals(ExerciseLibrary.elbowFlexion, ExerciseLibrary.decode(json).first())
    }

    @Test fun unknownLandmarkIsRejected() {
        val json = """[{"id":"x","region":"elbow","view":"side","kind":{"reps":{"low":1,"high":2}},"primary":{"tilt":{"a":"elbo","b":"wrist"}},"rules":[],"defaultTarget":1}]"""
        assertFailsWith<SerializationException> { ExerciseLibrary.decode(json) }
    }

    @Test fun unknownMeasureIsRejected() {
        val json = """[{"id":"x","region":"elbow","view":"side","kind":{"reps":{"low":1,"high":2}},"primary":{"twist":{"a":"elbow","b":"wrist"}},"rules":[],"defaultTarget":1}]"""
        assertFailsWith<SerializationException> { ExerciseLibrary.decode(json) }
    }

    @Test fun everyRegionHasAnExercise() {
        val covered = ExerciseLibrary.all.map { it.region }.toSet()
        for (region in listOf(BodyRegion.NECK, BodyRegion.SHOULDER, BodyRegion.ELBOW, BodyRegion.HIP, BodyRegion.KNEE, BodyRegion.ANKLE)) {
            assertTrue(region in covered, "No exercise for $region")
        }
    }

    /**
     * Standing still must read as rest with clean form, on both sides, for every exercise.
     * Catches a measure wired backwards (e.g. reading 180 when it should read 0).
     */
    @Test fun standingStillIsRest() {
        val pose = standingPose()
        for (exercise in ExerciseLibrary.all) {
            for (side in BodySide.entries) {
                val value = exercise.primary.value(pose, side)
                val rest = when (val kind = exercise.kind) {
                    is ExerciseDefinition.Kind.Reps -> kind.low
                    is ExerciseDefinition.Kind.Hold -> kind.threshold
                }
                assertTrue(value != null && value < rest, "${exercise.id} $side reads $value")
                for (rule in exercise.rules) {
                    assertEquals(false, rule.isBroken(pose, side), "${exercise.id} $side breaks ${rule.feedback}")
                }
            }
        }
    }

    @Test fun armRaisedForwardReadsShoulderFlexion() {
        // Right arm straight out in front (side view): elbow and wrist level with the shoulder.
        val pose = standingPose()
            .with(Joint.RIGHT_ELBOW, Point(90.0, 0.0))
            .with(Joint.RIGHT_WRIST, Point(220.0, 0.0))
        assertTrue(isClose(ExerciseLibrary.shoulderFlexion.primary.value(pose, BodySide.RIGHT), 90.0))
        assertTrue(ExerciseLibrary.shoulderFlexion.rules.all { it.isBroken(pose, BodySide.RIGHT) == false })
    }

    @Test fun shinLeaningForwardReadsDorsiflexion() {
        // Lunge: the knee travels forward over a planted ankle, shin 35° from vertical.
        val pose = standingPose()
        val ankle = pose[Joint.RIGHT_ANKLE]!!
        val r = 35 * PI / 180
        val lunge = pose.with(Joint.RIGHT_KNEE, Point(ankle.x + 200 * sin(r), ankle.y - 200 * cos(r)))
        assertTrue(isClose(ExerciseLibrary.ankleDorsiflexionLunge.primary.value(lunge, BodySide.RIGHT), 35.0))
    }

    @Test fun readsAHandWrittenHold() {
        val json = """[{"id":"ankle.dorsiflexion.lunge","region":"ankle","view":"side","kind":{"hold":{"threshold":15,"seconds":3}},"primary":{"fromVertical":{"from":"knee","to":"ankle"}},"rules":[{"feedback":"keepTrunkUpright","measure":{"fromVertical":{"from":"shoulder","to":"hip"}},"allowed":[0,30]}],"defaultTarget":35}]"""
        assertEquals(ExerciseLibrary.ankleDorsiflexionLunge, ExerciseLibrary.decode(json).first())
    }

    @Test fun elbowRuleCatchesShoulderCheating() {
        val rule = ExerciseLibrary.elbowFlexion.rules[0]
        assertEquals(false, rule.isBroken(elbowPose(100.0, upperArm = 5.0), BodySide.RIGHT))
        assertEquals(true, rule.isBroken(elbowPose(100.0, upperArm = 50.0), BodySide.RIGHT))
    }
}
