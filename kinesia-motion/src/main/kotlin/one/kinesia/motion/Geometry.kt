package one.kinesia.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot

/** Pure 2D math. Every result is in degrees. */
internal object Geometry {
    /** Inner angle at [vertex] between vertex→a and vertex→b. 0..180. */
    fun angle(vertex: Point, a: Point, b: Point): Double? {
        val v1x = a.x - vertex.x
        val v1y = a.y - vertex.y
        val v2x = b.x - vertex.x
        val v2y = b.y - vertex.y
        val l1 = hypot(v1x, v1y)
        val l2 = hypot(v2x, v2y)
        if (l1 <= 0 || l2 <= 0) return null
        val cosine = ((v1x * v2x + v1y * v2y) / (l1 * l2)).coerceIn(-1.0, 1.0)
        return acos(cosine) * 180 / PI
    }

    /**
     * Angle between the segment from→to and straight down.
     * 0 = pointing down, 90 = horizontal, 180 = pointing up.
     */
    fun fromVertical(from: Point, to: Point): Double? {
        val dx = to.x - from.x
        val dy = to.y - from.y
        val length = hypot(dx, dy)
        if (length <= 0) return null
        return acos((dy / length).coerceIn(-1.0, 1.0)) * 180 / PI
    }

    /** How tilted a line is from level. 0 = level, 90 = vertical. */
    fun tilt(a: Point, b: Point): Double? {
        val dx = abs(b.x - a.x)
        val dy = abs(b.y - a.y)
        if (dx + dy <= 0) return null
        return atan2(dy, dx) * 180 / PI
    }
}
