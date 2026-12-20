//
//  RepMotion.kt
//  KinesiaMotion
//
//  Created by Deiby Mejia Ruiz on 19/12/26.
//
//  One repetition as body points over time, so it can be played back (for example on a 3D avatar)
//  without keeping any video. MotionRecorder keeps the last seconds of poses and, when a clean rep
//  ends, cuts it out; the session keeps the rep with the highest peak. Same format as the iOS SDK.
//

package one.kinesia.motion

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.roundToLong

/** One repetition, frame by frame. Encodes to compact JSON (see [encoded]), the same on iOS. */
public data class RepMotion(
    val space: Space,
    /** Peak of the rep, in the exercise's unit. */
    val peak: Double,
    /** Seconds from the first frame. */
    val times: List<Double>,
    /** The measured value at each frame (smoothed, as on screen). null while not measured. */
    val values: List<Double?>,
    /** Per frame: x, y, z for each of [JOINTS], null where the joint wasn't seen. */
    val points: List<List<Double?>>,
    val version: Int = 1,
) {
    /** Where the points come from. */
    public enum class Space(public val rawValue: String) {
        /** 3D, in meters, y up, the patient's real left and right. Origin depends on the source. */
        WORLD("world"),
        /** The camera image: x right and y up, in image heights (0..1 for a point in view), z = 0. */
        IMAGE("image"),
    }

    val duration: Double get() = times.lastOrNull() ?: 0.0

    /** Where [joint] is at frame [index], or null. */
    public fun point(joint: Joint, index: Int): Point3? {
        val j = JOINTS.indexOf(joint)
        if (j < 0 || index !in points.indices) return null
        val frame = points[index]
        val x = frame[j * 3] ?: return null
        val y = frame[j * 3 + 1] ?: return null
        val z = frame[j * 3 + 2] ?: return null
        return Point3(x, y, z)
    }

    /** Compact JSON for storing (about 10–40 KB for a few seconds). */
    public fun encoded(): String = buildJsonObject {
        put("version", version)
        put("space", space.rawValue)
        put("peak", peak)
        put("joints", buildJsonArray { JOINTS.forEach { add(JsonPrimitive(jointName(it))) } })
        put("t", buildJsonArray { times.forEach { add(JsonPrimitive(it)) } })
        put("value", buildJsonArray { values.forEach { add(JsonPrimitive(it)) } })
        put("points", buildJsonArray {
            points.forEach { frame -> add(buildJsonArray { frame.forEach { add(JsonPrimitive(it)) } }) }
        })
    }.toString()

    public companion object {
        /** The joints a motion carries, in this order. Three numbers per joint per frame. */
        public val JOINTS: List<Joint> = listOf(
            Joint.NOSE, Joint.LEFT_EAR, Joint.RIGHT_EAR, Joint.NECK,
            Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER, Joint.LEFT_ELBOW, Joint.RIGHT_ELBOW, Joint.LEFT_WRIST, Joint.RIGHT_WRIST,
            Joint.LEFT_HIP, Joint.RIGHT_HIP, Joint.LEFT_KNEE, Joint.RIGHT_KNEE, Joint.LEFT_ANKLE, Joint.RIGHT_ANKLE,
            Joint.LEFT_TOE, Joint.RIGHT_TOE,
        )

        /** The iOS name of a joint: LEFT_SHOULDER → "leftShoulder". */
        public fun jointName(joint: Joint): String =
            joint.name.lowercase().split('_').mapIndexed { i, part -> if (i == 0) part else part.replaceFirstChar { it.uppercase() } }.joinToString("")

        /** Reads [encoded] JSON, also one written with the joints in another order. */
        public fun decode(json: String): RepMotion {
            val root = Json.parseToJsonElement(json).jsonObject
            val names = root.getValue("joints").jsonArray.map { it.jsonPrimitive.content }
            val index = names.withIndex().associate { it.value to it.index }
            val numbers = { array: JsonArray -> array.map { if (it is JsonNull) null else it.jsonPrimitive.doubleOrNull } }
            val raw = root.getValue("points").jsonArray.map { numbers(it.jsonArray) }
            return RepMotion(
                version = root.getValue("version").jsonPrimitive.int,
                space = Space.entries.first { it.rawValue == root.getValue("space").jsonPrimitive.content },
                peak = root.getValue("peak").jsonPrimitive.doubleOrNull ?: 0.0,
                times = numbers(root.getValue("t").jsonArray).map { it ?: 0.0 },
                values = numbers(root.getValue("value").jsonArray),
                points = raw.map { frame ->
                    JOINTS.flatMap { joint ->
                        val i = index[jointName(joint)]
                        if (i == null || frame.size < i * 3 + 3) listOf(null, null, null) else frame.subList(i * 3, i * 3 + 3)
                    }
                },
            )
        }
    }
}

/** Keeps the last seconds of poses and cuts out a finished rep. */
internal class MotionRecorder(
    /** How far back the recorder keeps poses. */
    private val keep: Double = 15.0,
    /** Frames kept per second in a cut rep (fewer if the camera gave fewer). */
    private val fps: Double = 30.0,
    /** Share of frames that must have 3D points for the rep to be stored in 3D. */
    private val worldShare: Double = 0.8,
) {
    private val frames = ArrayDeque<Pair<Pose, Double?>>()

    fun add(pose: Pose, value: Double?) {
        frames.addLast(pose to value)
        val oldest = pose.timestamp - keep
        while (frames.isNotEmpty() && frames.first().first.timestamp < oldest) frames.removeFirst()
    }

    fun clear(): Unit = frames.clear()

    /** The rep that just ended on the last frame, from rest to rest, with a little margin. */
    fun cut(rep: Rep, margin: Double = 0.25): RepMotion? {
        val end = frames.lastOrNull()?.first?.timestamp ?: return null
        val start = end - rep.duration - margin
        val slice = mutableListOf<Pair<Pose, Double?>>()
        for (frame in frames) {
            if (frame.first.timestamp < start) continue
            val last = slice.lastOrNull()
            if (last == null || frame.first.timestamp - last.first.timestamp >= 1 / fps - 1e-6) slice += frame
        }
        if (slice.size < 2) return null

        val withWorld = slice.count { (pose, _) -> RepMotion.JOINTS.any { pose.world[it] != null } }
        val space = if (withWorld >= slice.size * worldShare) RepMotion.Space.WORLD else RepMotion.Space.IMAGE
        val t0 = slice[0].first.timestamp
        fun round(value: Double, places: Double) = (value * places).roundToLong() / places

        val points = slice.map { (pose, _) ->
            RepMotion.JOINTS.flatMap { joint ->
                val p: Point3? = when (space) {
                    RepMotion.Space.WORLD -> pose.world[joint]
                    RepMotion.Space.IMAGE -> {
                        val height = pose.imageSize?.height ?: 1.0
                        pose[joint]?.let { Point3(it.x / height, -it.y / height, 0.0) }
                    }
                }
                if (p == null) listOf(null, null, null) else listOf(round(p.x, 1000.0), round(p.y, 1000.0), round(p.z, 1000.0))
            }
        }
        return RepMotion(
            space = space,
            peak = round(rep.peak, 10.0),
            times = slice.map { round(it.first.timestamp - t0, 1000.0) },
            values = slice.map { (_, value) -> value?.let { round(it, 10.0) } },
            points = points,
        )
    }
}
