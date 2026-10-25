package one.kinesia.motion

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import one.kinesia.motion.ExerciseDefinition.Kind
import one.kinesia.motion.Measure.Flexion
import one.kinesia.motion.Measure.FromVertical
import one.kinesia.motion.Measure.Tilt

/**
 * The built-in catalog, the same as the iOS SDK's: same ids, measures, thresholds and rules.
 * Each exercise is data, not code: adding one never touches the engine.
 */
public object ExerciseLibrary {

    /**
     * Elbow flexion, standing, seen from the side.
     * Form: the upper arm stays by the body, so the shoulder can't do the work.
     */
    public val elbowFlexion: ExerciseDefinition = ExerciseDefinition(
        id = "elbow.flexion",
        region = BodyRegion.ELBOW,
        view = CameraView.SIDE,
        kind = Kind.Reps(low = 30.0, high = 90.0),
        primary = Flexion("shoulder", "elbow", "wrist"),
        rules = listOf(
            FormRule(FormFeedback.KEEP_UPPER_ARM_STILL, FromVertical("shoulder", "elbow"), 0.0..30.0),
        ),
        defaultTarget = 120.0,
    )

    /**
     * Standing knee flexion (heel to glute), seen from the side.
     * Form: the thigh stays vertical and the trunk upright, so it isn't a squat or a lean.
     */
    public val kneeFlexionStanding: ExerciseDefinition = ExerciseDefinition(
        id = "knee.flexion.standing",
        region = BodyRegion.KNEE,
        view = CameraView.SIDE,
        kind = Kind.Reps(low = 20.0, high = 60.0),
        primary = Flexion("hip", "knee", "ankle"),
        rules = listOf(
            FormRule(FormFeedback.KEEP_THIGH_STILL, FromVertical("hip", "knee"), 0.0..25.0),
            FormRule(FormFeedback.KEEP_TRUNK_UPRIGHT, FromVertical("shoulder", "hip"), 0.0..20.0),
        ),
        defaultTarget = 110.0,
    )

    // Shoulder

    /**
     * Shoulder flexion (arm forward and up), standing, seen from the side.
     * Form: the elbow stays straight and the trunk doesn't lean back to fake height.
     */
    public val shoulderFlexion: ExerciseDefinition = ExerciseDefinition(
        id = "shoulder.flexion",
        region = BodyRegion.SHOULDER,
        view = CameraView.SIDE,
        kind = Kind.Reps(low = 30.0, high = 90.0),
        primary = FromVertical("shoulder", "elbow"),
        rules = listOf(
            FormRule(FormFeedback.KEEP_ELBOW_STRAIGHT, Flexion("shoulder", "elbow", "wrist"), 0.0..25.0),
            FormRule(FormFeedback.KEEP_TRUNK_UPRIGHT, FromVertical("shoulder", "hip"), 0.0..15.0),
        ),
        defaultTarget = 160.0,
    )

    /**
     * Shoulder abduction (arm out to the side and up), standing, seen from the front.
     * Form: elbow straight, no shrugging and no leaning to the other side.
     */
    public val shoulderAbduction: ExerciseDefinition = ExerciseDefinition(
        id = "shoulder.abduction",
        region = BodyRegion.SHOULDER,
        view = CameraView.FRONT,
        kind = Kind.Reps(low = 30.0, high = 90.0),
        primary = FromVertical("shoulder", "elbow"),
        rules = listOf(
            FormRule(FormFeedback.KEEP_ELBOW_STRAIGHT, Flexion("shoulder", "elbow", "wrist"), 0.0..25.0),
            FormRule(FormFeedback.KEEP_SHOULDERS_LEVEL, Tilt("shoulder", "opposite.shoulder"), 0.0..15.0),
            FormRule(FormFeedback.KEEP_TRUNK_UPRIGHT, FromVertical("shoulder", "hip"), 0.0..15.0),
        ),
        defaultTarget = 160.0,
    )

    // Hip

    /**
     * Standing hip flexion with the knee bent (marching), seen from the side.
     * Form: the trunk stays upright, so leaning back doesn't add degrees.
     */
    public val hipFlexionStanding: ExerciseDefinition = ExerciseDefinition(
        id = "hip.flexion.standing",
        region = BodyRegion.HIP,
        view = CameraView.SIDE,
        kind = Kind.Reps(low = 20.0, high = 50.0),
        primary = FromVertical("hip", "knee"),
        rules = listOf(
            FormRule(FormFeedback.KEEP_TRUNK_UPRIGHT, FromVertical("shoulder", "hip"), 0.0..15.0),
        ),
        defaultTarget = 90.0,
    )

    /**
     * Standing hip abduction (leg out to the side), seen from the front.
     * Form: knee straight, hips level (no hiking the pelvis) and trunk upright.
     */
    public val hipAbductionStanding: ExerciseDefinition = ExerciseDefinition(
        id = "hip.abduction.standing",
        region = BodyRegion.HIP,
        view = CameraView.FRONT,
        kind = Kind.Reps(low = 10.0, high = 20.0),
        primary = FromVertical("hip", "ankle"),
        rules = listOf(
            FormRule(FormFeedback.KEEP_KNEE_STRAIGHT, Flexion("hip", "knee", "ankle"), 0.0..20.0),
            FormRule(FormFeedback.KEEP_HIPS_LEVEL, Tilt("hip", "opposite.hip"), 0.0..10.0),
            FormRule(FormFeedback.KEEP_TRUNK_UPRIGHT, FromVertical("shoulder", "hip"), 0.0..15.0),
        ),
        defaultTarget = 40.0,
    )

    // Ankle

    /**
     * Ankle dorsiflexion as a weight-bearing lunge, seen from the side, held at the end.
     * We read the shin's forward lean (tibial inclination), which tracks dorsiflexion while
     * the heel stays on the floor. The app must ask for that.
     */
    public val ankleDorsiflexionLunge: ExerciseDefinition = ExerciseDefinition(
        id = "ankle.dorsiflexion.lunge",
        region = BodyRegion.ANKLE,
        view = CameraView.SIDE,
        kind = Kind.Hold(threshold = 15.0, seconds = 3.0),
        primary = FromVertical("knee", "ankle"),
        rules = listOf(
            FormRule(FormFeedback.KEEP_TRUNK_UPRIGHT, FromVertical("shoulder", "hip"), 0.0..30.0),
        ),
        defaultTarget = 35.0,
    )

    // Neck

    /**
     * Neck side bend (ear toward shoulder), seated or standing, seen from the front.
     * Form: shoulders stay level, so the ear comes down instead of the shoulder going up.
     * The tilt has no direction: run it once per side.
     */
    public val neckLateralFlexion: ExerciseDefinition = ExerciseDefinition(
        id = "neck.lateralFlexion",
        region = BodyRegion.NECK,
        view = CameraView.FRONT,
        kind = Kind.Reps(low = 10.0, high = 20.0),
        primary = Tilt("ear", "opposite.ear"),
        rules = listOf(
            FormRule(FormFeedback.KEEP_SHOULDERS_LEVEL, Tilt("shoulder", "opposite.shoulder"), 0.0..10.0),
        ),
        defaultTarget = 40.0,
    )

    public val all: List<ExerciseDefinition> = listOf(
        elbowFlexion,
        kneeFlexionStanding,
        shoulderFlexion,
        shoulderAbduction,
        hipFlexionStanding,
        hipAbductionStanding,
        ankleDorsiflexionLunge,
        neckLateralFlexion,
    )

    public fun definition(id: String): ExerciseDefinition? = all.firstOrNull { it.id == id }

    public fun definitions(region: BodyRegion): List<ExerciseDefinition> = all.filter { it.region == region }

    // JSON

    /** The JSON settings for exercises: the same layout the iOS SDK reads and writes. */
    public val json: Json = Json {
        encodeDefaults = true
        prettyPrint = true
    }

    /**
     * Reads exercises from JSON: a file bundled with the app today, a download tomorrow.
     * Throws [kotlinx.serialization.SerializationException] (an [IllegalArgumentException]) on bad input.
     */
    public fun decode(text: String): List<ExerciseDefinition> =
        json.decodeFromString(ListSerializer(ExerciseDefinition.serializer()), text)

    public fun encode(definitions: List<ExerciseDefinition>): String =
        json.encodeToString(ListSerializer(ExerciseDefinition.serializer()), definitions)
}
