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

    /** Angle between the directions from→to and otherFrom→otherTo, wherever they are. 0..180. */
    fun between(from: Point, to: Point, otherFrom: Point, otherTo: Point): Double? =
        angle(Point.ZERO, Point(to.x - from.x, to.y - from.y), Point(otherTo.x - otherFrom.x, otherTo.y - otherFrom.y))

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

    /**
     * Angle between the line from→to and the line level→levelTo, signed by which end is higher:
     * positive when [to] is above [from] (on the side of the reference line that faces the top of
     * the image), negative when it is below. -90..90; 0 = the two lines run together.
     */
    fun lift(from: Point, to: Point, level: Point, levelTo: Point): Double? {
        val dx = to.x - from.x
        val dy = to.y - from.y
        var rx = levelTo.x - level.x
        var ry = levelTo.y - level.y
        if (hypot(dx, dy) <= 0 || hypot(rx, ry) <= 0) return null
        // Point the reference to the right so the perpendicular below faces the top of the image.
        if (rx < 0 || (rx == 0.0 && ry > 0)) {
            rx = -rx
            ry = -ry
        }
        val along = dx * rx + dy * ry
        // (ry, -rx) is the reference's normal toward the top (y grows downward).
        val up = dx * ry - dy * rx
        return atan2(up, abs(along)) * 180 / PI
    }
}

/** The same measures in 3D: meters, y up. Every result is in degrees. */
internal object Geometry3D {
    /** Inner angle at [vertex] between vertex→a and vertex→b. 0..180. */
    fun angle(vertex: Point3, a: Point3, b: Point3): Double? {
        val v1 = a - vertex
        val v2 = b - vertex
        val l1 = v1.length
        val l2 = v2.length
        if (l1 <= 0 || l2 <= 0) return null
        val cosine = ((v1 dot v2) / (l1 * l2)).coerceIn(-1.0, 1.0)
        return acos(cosine) * 180 / PI
    }

    /** Angle between the directions from→to and otherFrom→otherTo, wherever they are. 0..180. */
    fun between(from: Point3, to: Point3, otherFrom: Point3, otherTo: Point3): Double? =
        angle(Point3(0.0, 0.0, 0.0), to - from, otherTo - otherFrom)

    /**
     * Angle between the segment from→to and straight down (−y).
     * 0 = pointing down, 90 = horizontal, 180 = pointing up.
     */
    fun fromVertical(from: Point3, to: Point3): Double? {
        val d = to - from
        val length = d.length
        if (length <= 0) return null
        return acos((-d.y / length).coerceIn(-1.0, 1.0)) * 180 / PI
    }

    /** How tilted a line is from the horizontal plane. 0 = level, 90 = vertical. */
    fun tilt(a: Point3, b: Point3): Double? {
        val d = b - a
        val horizontal = hypot(d.x, d.z)
        if (horizontal + abs(d.y) <= 0) return null
        return atan2(abs(d.y), horizontal) * 180 / PI
    }
}
