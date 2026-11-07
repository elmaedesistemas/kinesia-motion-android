package one.kinesia.motion

/** A point in image pixels, y growing downward. */
public data class Point(val x: Double, val y: Double) {
    public companion object {
        public val ZERO: Point = Point(0.0, 0.0)
    }
}

/** A 3D position in meters, y pointing up. */
public data class Point3(val x: Double, val y: Double, val z: Double) {
    internal operator fun minus(other: Point3): Point3 = Point3(x - other.x, y - other.y, z - other.z)
    internal infix fun dot(other: Point3): Double = x * other.x + y * other.y + z * other.z
    internal val length: Double get() = kotlin.math.sqrt(this dot this)
}

/** Width and height in pixels. */
public data class Size(val width: Double, val height: Double)

/**
 * One frame of body landmarks.
 *
 * Contract (the adapter that builds poses must respect it):
 * - Coordinates are in image pixels, with y growing **downward**.
 * - Sides are **anatomical**: the patient's real left and right, already un-mirrored.
 * - Only confident points are included (low-confidence joints are left out).
 * - `confidence` is optional: a source that doesn't know leaves it empty.
 * - `world` is optional too: 3D positions for the same joints, in meters, with y pointing **up**
 *   (the camera held upright). The origin depends on the source; only directions matter.
 *   A world point is only given for a joint that is also in `points`.
 */
public data class Pose(
    val points: Map<Joint, Point>,
    /** Seconds. Only differences matter, so any monotonic clock works. */
    val timestamp: Double,
    /** Size of the image the points were measured in. Lets a UI draw them over the camera. */
    val imageSize: Size? = null,
    /** How sure the detector is of each point, 0..1. */
    val confidence: Map<Joint, Double> = emptyMap(),
    /**
     * 3D positions in meters, y up. Empty when the source only sees the image.
     * When a measure has every joint it needs here, it is measured in 3D.
     */
    val world: Map<Joint, Point3> = emptyMap(),
) {
    public operator fun get(joint: Joint): Point? = points[joint]

    /** The same pose without its 3D points, so every measure reads the image. */
    public val imageOnly: Pose get() = copy(world = emptyMap())

    /** The weakest confidence among [joints] that are in view. null when the source gives none. */
    public fun confidence(of: List<Joint>): Double? =
        of.mapNotNull { if (points[it] == null) null else confidence[it] }.minOrNull()
}
