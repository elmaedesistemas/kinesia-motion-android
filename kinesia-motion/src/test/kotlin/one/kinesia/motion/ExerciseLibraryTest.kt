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
                "shoulder.extension", "hip.extension.standing", "trunk.flexion", "trunk.lateralFlexion",
                "ankle.dorsiflexion.lying", "ankle.plantarflexion.lying", "ankle.inversion.lying", "ankle.eversion.lying",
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
        for (region in listOf(BodyRegion.NECK, BodyRegion.SHOULDER, BodyRegion.ELBOW, BodyRegion.BACK, BodyRegion.HIP, BodyRegion.KNEE, BodyRegion.ANKLE)) {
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

    @Test fun lyingFootReadsBothWaysFromNeutral() {
        val cameras = listOf(0.0 to false, 35.0 to false, 90.0 to false, 0.0 to true, -20.0 to true)
        for (foot in listOf(-40.0, -10.0, 0.0, 15.0, 25.0)) {
            for ((roll, flipped) in cameras) {
                val pose = lyingFootPose(foot, roll, flipped)
                assertTrue(isClose(ExerciseLibrary.ankleDorsiflexionLying.primary.value(pose, BodySide.RIGHT), foot))
                assertTrue(isClose(ExerciseLibrary.anklePlantarflexionLying.primary.value(pose, BodySide.RIGHT), -foot))
            }
        }
    }

    @Test fun lyingFootReadsTheSameIn3D() {
        val flat = lyingFootPose(12.0)
        val pose = flat.copy(world = flat.points.mapValues { (_, p) -> Point3(p.x / 1000, -p.y / 1000, 0.0) })
        assertTrue(isClose(ExerciseLibrary.ankleDorsiflexionLying.primary.worldValue(pose, BodySide.RIGHT), 12.0))
        assertTrue(isClose(ExerciseLibrary.anklePlantarflexionLying.primary.worldValue(pose, BodySide.RIGHT), -12.0))
    }

    @Test fun lyingFootCountsWithOnlyTheShinAndFootInView() {
        // Relaxed (toes down), up to the end of the range, back past neutral, twice.
        val trip = List(12) { -15.0 } + List(20) { 30.0 } + List(12) { -15.0 }
        for ((exercise, sign) in listOf(ExerciseLibrary.ankleDorsiflexionLying to 1.0, ExerciseLibrary.anklePlantarflexionLying to -1.0)) {
            val session = MotionSession(exercise, BodySide.RIGHT)
            (trip + trip).forEachIndexed { index, value ->
                session.process(lyingFootPose(value * sign, time = index / 24.0))
            }
            assertEquals(2, session.snapshot.value.repCount)
            assertTrue(kotlin.math.abs(session.snapshot.value.best - 30) < 0.5)
            assertTrue(session.snapshot.value.setupIssues.isEmpty())
        }
    }

    @Test fun lyingFootNeedsTheToe() {
        val pose = lyingFootPose(10.0).with(Joint.RIGHT_TOE, null)
        assertNull(ExerciseLibrary.ankleDorsiflexionLying.primary.value(pose, BodySide.RIGHT))
    }

    @Test fun readsAHandWrittenLyingAnkle() {
        val json = """[{"id":"ankle.dorsiflexion.lying","region":"ankle","view":"side","kind":{"reps":{"low":2,"high":6}},"primary":{"closing":{"from":"ankle","to":"knee","otherFrom":"heel","otherTo":"toe"}},"rules":[],"defaultTarget":20}]"""
        assertEquals(ExerciseLibrary.ankleDorsiflexionLying, ExerciseLibrary.decode(json).first())
    }

    @Test fun readsAHandWrittenHold() {
        val json = """[{"id":"ankle.dorsiflexion.lunge","region":"ankle","view":"side","kind":{"hold":{"threshold":15,"seconds":3}},"primary":{"fromVertical":{"from":"knee","to":"ankle"}},"rules":[{"feedback":"keepTrunkUpright","measure":{"fromVertical":{"from":"shoulder","to":"hip"}},"allowed":[0,30]}],"defaultTarget":35}]"""
        assertEquals(ExerciseLibrary.ankleDorsiflexionLunge, ExerciseLibrary.decode(json).first())
    }

    @Test fun armBehindReadsShoulderExtension() {
        // Right arm straight back, 40° behind the body (side view).
        val pose = standingPose()
        val shoulder = pose[Joint.RIGHT_SHOULDER]!!
        val r = 40 * PI / 180
        val back = pose
            .with(Joint.RIGHT_ELBOW, Point(shoulder.x - 150 * sin(r), shoulder.y + 150 * cos(r)))
            .with(Joint.RIGHT_WRIST, Point(shoulder.x - 280 * sin(r), shoulder.y + 280 * cos(r)))
        val exercise = ExerciseLibrary.shoulderExtension
        assertTrue(isClose(exercise.primary.value(back, BodySide.RIGHT), 40.0))
        assertTrue(exercise.rules.all { it.isBroken(back, BodySide.RIGHT) == false })
    }

    @Test fun legBackReadsHipExtension() {
        // Right leg straight back, 20° behind the body (side view).
        val pose = standingPose()
        val hip = pose[Joint.RIGHT_HIP]!!
        val r = 20 * PI / 180
        val back = pose
            .with(Joint.RIGHT_KNEE, Point(hip.x - 200 * sin(r), hip.y + 200 * cos(r)))
            .with(Joint.RIGHT_ANKLE, Point(hip.x - 400 * sin(r), hip.y + 400 * cos(r)))
        val exercise = ExerciseLibrary.hipExtensionStanding
        assertTrue(isClose(exercise.primary.value(back, BodySide.RIGHT), 20.0))
        assertTrue(exercise.rules.all { it.isBroken(back, BodySide.RIGHT) == false })
    }

    @Test fun bendingForwardReadsTrunkFlexion() {
        // Trunk pivots 70° forward over the hips, knees straight (side view).
        var pose = standingPose()
        val r = 70 * PI / 180
        for (side in BodySide.entries) {
            val hip = pose[Joint.hip(side)]!!
            pose = pose.with(Joint.shoulder(side), Point(hip.x + 300 * sin(r), hip.y - 300 * cos(r)))
        }
        val exercise = ExerciseLibrary.trunkFlexion
        assertTrue(isClose(exercise.primary.value(pose, BodySide.RIGHT), 70.0))
        assertTrue(exercise.rules.all { it.isBroken(pose, BodySide.RIGHT) == false })
    }

    @Test fun sideBendReadsTrunkLateralFlexion() {
        // The midline tilts 30° to one side over level hips (front view).
        val pose = standingPose()
        val root = pose[Joint.ROOT]!!
        val r = 30 * PI / 180
        val bent = pose.with(Joint.NECK, Point(root.x + 300 * sin(r), root.y - 300 * cos(r)))
        val exercise = ExerciseLibrary.trunkLateralFlexion
        for (side in BodySide.entries) {
            assertTrue(isClose(exercise.primary.value(bent, side), 30.0))
            assertTrue(exercise.rules.all { it.isBroken(bent, side) == false })
        }
    }

    @Test fun trunkSideBendRuleCatchesHipHike() {
        val pose = standingPose().with(Joint.RIGHT_HIP, Point(-42.0, 270.0))
        assertEquals(true, ExerciseLibrary.trunkLateralFlexion.rules[0].isBroken(pose, BodySide.RIGHT))
    }

    @Test fun elbowRuleCatchesShoulderCheating() {
        val rule = ExerciseLibrary.elbowFlexion.rules[0]
        assertEquals(false, rule.isBroken(elbowPose(100.0, upperArm = 5.0), BodySide.RIGHT))
        assertEquals(true, rule.isBroken(elbowPose(100.0, upperArm = 50.0), BodySide.RIGHT))
    }
}
