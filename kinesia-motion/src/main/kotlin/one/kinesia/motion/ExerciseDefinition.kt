package one.kinesia.motion

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

@Serializable
public enum class BodyRegion {
    @SerialName("neck") NECK,
    @SerialName("shoulder") SHOULDER,
    @SerialName("elbow") ELBOW,
    @SerialName("wrist") WRIST,
    @SerialName("back") BACK,
    @SerialName("hip") HIP,
    @SerialName("knee") KNEE,
    @SerialName("ankle") ANKLE;

    public val rawValue: String get() = serializer().descriptor.getElementName(ordinal)
}

/** Where the camera must see the patient from. */
@Serializable
public enum class CameraView {
    @SerialName("side") SIDE,
    @SerialName("front") FRONT;

    public val rawValue: String get() = serializer().descriptor.getElementName(ordinal)
}

/** Everything the engine needs to know about one exercise. Pure data: JSON in, JSON out. */
@Serializable
public data class ExerciseDefinition(
    /** Stable id, e.g. "elbow.flexion". Saved in sessions, never rename. */
    val id: String,
    val region: BodyRegion,
    val view: CameraView,
    val kind: Kind,
    /** The main value: what we chart and compare with the target. */
    val primary: Measure,
    val rules: List<FormRule> = emptyList(),
    @Serializable(with = DegreesSerializer::class)
    val defaultTarget: Double,
) {
    @Serializable(with = KindSerializer::class)
    public sealed interface Kind {
        /**
         * Move away from rest and come back. A rep counts when the movement
         * passes [high] and then returns below [low] (hysteresis kills jitter).
         */
        @Serializable
        public data class Reps(
            @Serializable(with = DegreesSerializer::class) val low: Double,
            @Serializable(with = DegreesSerializer::class) val high: Double,
        ) : Kind

        /**
         * Reach the end of the range and stay there. A hold counts once the value
         * stays above [threshold] and steady for [seconds]; its value is the median
         * of that window. The patient goes back below [threshold] before the next one.
         */
        @Serializable
        public data class Hold(
            @Serializable(with = DegreesSerializer::class) val threshold: Double,
            @Serializable(with = DegreesSerializer::class) val seconds: Double,
        ) : Kind
    }

    /** Every joint the exercise reads: the primary measure first, then the form rules'. */
    public fun joints(side: BodySide): List<Joint> =
        (listOf(primary) + rules.map { it.measure })
            .flatMap { it.joints(side) }
            .distinct()

    /**
     * Whether it reads the big or small toe, which the body detectors don't see: the app has to
     * run a foot detector too ([RTMPoseFoot]).
     */
    public val needsFootDetector: Boolean
        get() = joints(BodySide.LEFT).any {
            it in setOf(Joint.LEFT_BIG_TOE, Joint.RIGHT_BIG_TOE, Joint.LEFT_SMALL_TOE, Joint.RIGHT_SMALL_TOE)
        }
}

internal object KindSerializer : KeyedSerializer<ExerciseDefinition.Kind>("one.kinesia.motion.ExerciseDefinition.Kind") {
    override fun encodeCase(value: ExerciseDefinition.Kind, json: Json): Pair<String, JsonElement> = when (value) {
        is ExerciseDefinition.Kind.Reps -> "reps" to json.encodeToJsonElement(ExerciseDefinition.Kind.Reps.serializer(), value)
        is ExerciseDefinition.Kind.Hold -> "hold" to json.encodeToJsonElement(ExerciseDefinition.Kind.Hold.serializer(), value)
    }

    override fun decodeCase(key: String, body: JsonElement, json: Json): ExerciseDefinition.Kind? = when (key) {
        "reps" -> json.decodeFromJsonElement(ExerciseDefinition.Kind.Reps.serializer(), body)
        "hold" -> json.decodeFromJsonElement(ExerciseDefinition.Kind.Hold.serializer(), body)
        else -> null
    }
}
