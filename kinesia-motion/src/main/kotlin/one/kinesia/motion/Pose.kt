package one.kinesia.motion

/** A point in image pixels, y growing downward. */
public data class Point(val x: Double, val y: Double) {
    public companion object {
        public val ZERO: Point = Point(0.0, 0.0)
    }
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
 */
public data class Pose(
    val points: Map<Joint, Point>,
    /** Seconds. Only differences matter, so any monotonic clock works. */
    val timestamp: Double,
    /** Size of the image the points were measured in. Lets a UI draw them over the camera. */
    val imageSize: Size? = null,
    /** How sure the detector is of each point, 0..1. */
    val confidence: Map<Joint, Double> = emptyMap(),
) {
    public operator fun get(joint: Joint): Point? = points[joint]

    /** The weakest confidence among [joints] that are in view. null when the source gives none. */
    public fun confidence(of: List<Joint>): Double? =
        of.mapNotNull { if (points[it] == null) null else confidence[it] }.minOrNull()
}
