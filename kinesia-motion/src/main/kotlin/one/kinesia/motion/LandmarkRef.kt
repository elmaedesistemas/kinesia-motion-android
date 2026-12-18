package one.kinesia.motion

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * A body landmark relative to the exercised side, so one exercise works for left and right.
 * In JSON it's a plain string: "elbow" (active side) or "opposite.shoulder".
 */
@Serializable(with = LandmarkRefSerializer::class)
public data class LandmarkRef(val landmark: Landmark, val isOpposite: Boolean = false) {
    public enum class Landmark {
        NOSE, NECK, ROOT, EYE, EAR, SHOULDER, ELBOW, WRIST, HIP, KNEE, ANKLE, HEEL, TOE, BIG_TOE, SMALL_TOE;

        /** The name in JSON, the same as iOS: "knee", "bigToe". */
        public val rawValue: String
            get() = name.lowercase().split("_").mapIndexed { i, part -> if (i == 0) part else part.replaceFirstChar(Char::uppercase) }.joinToString("")
    }

    public val stringValue: String
        get() = if (isOpposite) "opposite.${landmark.rawValue}" else landmark.rawValue

    /** The concrete joint once we know which side is being exercised. */
    public fun joint(activeSide: BodySide): Joint {
        val side = if (isOpposite) activeSide.opposite else activeSide
        return when (landmark) {
            Landmark.NOSE -> Joint.NOSE
            Landmark.NECK -> Joint.NECK
            Landmark.ROOT -> Joint.ROOT
            Landmark.EYE -> Joint.eye(side)
            Landmark.EAR -> Joint.ear(side)
            Landmark.SHOULDER -> Joint.shoulder(side)
            Landmark.ELBOW -> Joint.elbow(side)
            Landmark.WRIST -> Joint.wrist(side)
            Landmark.HIP -> Joint.hip(side)
            Landmark.KNEE -> Joint.knee(side)
            Landmark.ANKLE -> Joint.ankle(side)
            Landmark.HEEL -> Joint.heel(side)
            Landmark.TOE -> Joint.toe(side)
            Landmark.BIG_TOE -> Joint.bigToe(side)
            Landmark.SMALL_TOE -> Joint.smallToe(side)
        }
    }

    override fun toString(): String = stringValue

    public companion object {
        /** "elbow" or "opposite.shoulder". null for anything else. */
        public fun parse(string: String): LandmarkRef? {
            val parts = string.split(".")
            fun landmark(raw: String) = Landmark.entries.firstOrNull { it.rawValue == raw }
            return when (parts.size) {
                1 -> landmark(parts[0])?.let { LandmarkRef(it) }
                2 -> if (parts[0] == "opposite") landmark(parts[1])?.let { LandmarkRef(it, isOpposite = true) } else null
                else -> null
            }
        }

        /** Lets the library write `ref("shoulder")`. Throws on a typo, like Swift's string literals. */
        public fun of(string: String): LandmarkRef =
            requireNotNull(parse(string)) { "Unknown landmark: $string" }
    }
}

internal object LandmarkRefSerializer : KSerializer<LandmarkRef> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("one.kinesia.motion.LandmarkRef", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: LandmarkRef) = encoder.encodeString(value.stringValue)

    override fun deserialize(decoder: Decoder): LandmarkRef {
        val text = decoder.decodeString()
        return LandmarkRef.parse(text) ?: throw SerializationException("Unknown landmark '$text'")
    }
}
