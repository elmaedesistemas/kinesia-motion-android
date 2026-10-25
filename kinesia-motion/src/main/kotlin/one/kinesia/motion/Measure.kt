package one.kinesia.motion

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** Something we can read from a pose, in degrees. Pure data: it can live in JSON. */
@Serializable(with = MeasureSerializer::class)
public sealed interface Measure {
    /** Inner angle at [vertex] (0..180). */
    @Serializable
    public data class Angle(val a: LandmarkRef, val vertex: LandmarkRef, val b: LandmarkRef) : Measure {
        public constructor(a: String, vertex: String, b: String) :
            this(LandmarkRef.of(a), LandmarkRef.of(vertex), LandmarkRef.of(b))
    }

    /** 180 − inner angle: 0 = straight limb, grows as it bends. */
    @Serializable
    public data class Flexion(val a: LandmarkRef, val vertex: LandmarkRef, val b: LandmarkRef) : Measure {
        public constructor(a: String, vertex: String, b: String) :
            this(LandmarkRef.of(a), LandmarkRef.of(vertex), LandmarkRef.of(b))
    }

    /** Segment from→to against straight down (0 down, 90 horizontal, 180 up). */
    @Serializable
    public data class FromVertical(val from: LandmarkRef, val to: LandmarkRef) : Measure {
        public constructor(from: String, to: String) : this(LandmarkRef.of(from), LandmarkRef.of(to))
    }

    /** Line between two landmarks against level (0 level, 90 vertical). */
    @Serializable
    public data class Tilt(val a: LandmarkRef, val b: LandmarkRef) : Measure {
        public constructor(a: String, b: String) : this(LandmarkRef.of(a), LandmarkRef.of(b))
    }

    public fun value(pose: Pose, side: BodySide): Double? {
        fun point(ref: LandmarkRef) = pose[ref.joint(side)]

        return when (this) {
            is Angle -> {
                val pa = point(a) ?: return null
                val pv = point(vertex) ?: return null
                val pb = point(b) ?: return null
                Geometry.angle(pv, pa, pb)
            }
            is Flexion -> Angle(a, vertex, b).value(pose, side)?.let { 180 - it }
            is FromVertical -> {
                val pf = point(from) ?: return null
                val pt = point(to) ?: return null
                Geometry.fromVertical(pf, pt)
            }
            is Tilt -> {
                val pa = point(a) ?: return null
                val pb = point(b) ?: return null
                Geometry.tilt(pa, pb)
            }
        }
    }

    /** The joints this measure needs to see. Used for "show your whole arm" guidance. */
    public fun joints(side: BodySide): List<Joint> {
        val refs = when (this) {
            is Angle -> listOf(a, vertex, b)
            is Flexion -> listOf(a, vertex, b)
            is FromVertical -> listOf(from, to)
            is Tilt -> listOf(a, b)
        }
        return refs.map { it.joint(side) }
    }
}

internal object MeasureSerializer : KeyedSerializer<Measure>("one.kinesia.motion.Measure") {
    override fun encodeCase(value: Measure, json: Json): Pair<String, JsonElement> = when (value) {
        is Measure.Angle -> "angle" to json.encodeToJsonElement(Measure.Angle.serializer(), value)
        is Measure.Flexion -> "flexion" to json.encodeToJsonElement(Measure.Flexion.serializer(), value)
        is Measure.FromVertical -> "fromVertical" to json.encodeToJsonElement(Measure.FromVertical.serializer(), value)
        is Measure.Tilt -> "tilt" to json.encodeToJsonElement(Measure.Tilt.serializer(), value)
    }

    override fun decodeCase(key: String, body: JsonElement, json: Json): Measure? = when (key) {
        "angle" -> json.decodeFromJsonElement(Measure.Angle.serializer(), body)
        "flexion" -> json.decodeFromJsonElement(Measure.Flexion.serializer(), body)
        "fromVertical" -> json.decodeFromJsonElement(Measure.FromVertical.serializer(), body)
        "tilt" -> json.decodeFromJsonElement(Measure.Tilt.serializer(), body)
        else -> null
    }
}
