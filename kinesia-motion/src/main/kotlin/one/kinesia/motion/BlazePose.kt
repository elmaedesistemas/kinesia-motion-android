package one.kinesia.motion

/**
 * BlazePose's 33 landmarks (MediaPipe Pose Landmarker, also on the web) turned into a [Pose].
 * Pure Kotlin so the conversion is tested on the JVM; the camera module only feeds it numbers.
 */
public object BlazePose {
    /** One detector landmark: x and y normalized to 0..1 (origin top-left), confidence 0..1 if known. */
    public data class Landmark(val x: Double, val y: Double, val confidence: Double? = null)

    /**
     * One detector world landmark, as MediaPipe gives it: meters, origin between the hips,
     * x to the image's right, y **down**, z away from the camera.
     */
    public data class WorldLandmark(val x: Double, val y: Double, val z: Double)

    /** BlazePose index of each of our joints. Neck and root don't exist there: see [pose]. */
    internal val indices: Map<Joint, Int> = mapOf(
        Joint.NOSE to 0,
        Joint.LEFT_EYE to 2, Joint.RIGHT_EYE to 5,
        Joint.LEFT_EAR to 7, Joint.RIGHT_EAR to 8,
        Joint.LEFT_SHOULDER to 11, Joint.RIGHT_SHOULDER to 12,
        Joint.LEFT_ELBOW to 13, Joint.RIGHT_ELBOW to 14,
        Joint.LEFT_WRIST to 15, Joint.RIGHT_WRIST to 16,
        Joint.LEFT_HIP to 23, Joint.RIGHT_HIP to 24,
        Joint.LEFT_KNEE to 25, Joint.RIGHT_KNEE to 26,
        Joint.LEFT_ANKLE to 27, Joint.RIGHT_ANKLE to 28,
        Joint.LEFT_HEEL to 29, Joint.RIGHT_HEEL to 30,
        Joint.LEFT_TOE to 31, Joint.RIGHT_TOE to 32,
    )

    /**
     * Builds a pose in image pixels, y down, sides as the patient's.
     *
     * - [landmarks] empty (nobody in view) gives an empty pose, which tells the session
     *   the person left the frame.
     * - Points under [minimumConfidence] are left out. A landmark without confidence is kept.
     * - Neck and root are the midpoints of the shoulders and the hips, like Apple Vision's.
     * - [mirrored]: the image the detector saw was a mirror image (a selfie preview), so its
     *   "left" is the patient's real right. Coordinates stay in that image, to match the preview.
     * - [worldLandmarks] (same 33 indices) add 3D points, turned to y up, for the joints kept
     *   in 2D. Empty: the pose is 2D only.
     */
    public fun pose(
        landmarks: List<Landmark>,
        imageSize: Size,
        timestamp: Double,
        mirrored: Boolean = false,
        minimumConfidence: Double = 0.3,
        worldLandmarks: List<WorldLandmark> = emptyList(),
    ): Pose {
        val points = mutableMapOf<Joint, Point>()
        val confidence = mutableMapOf<Joint, Double>()
        val world = mutableMapOf<Joint, Point3>()

        for ((detected, index) in indices) {
            val landmark = landmarks.getOrNull(index) ?: continue
            val score = landmark.confidence
            if (score != null && score <= minimumConfidence) continue
            val joint = if (mirrored) detected.mirrored else detected
            points[joint] = Point(landmark.x * imageSize.width, landmark.y * imageSize.height)
            if (score != null) confidence[joint] = score
            // y down → y up. Flipping z too keeps the axes right-handed; angles don't change.
            worldLandmarks.getOrNull(index)?.let { world[joint] = Point3(it.x, -it.y, -it.z) }
        }

        fun midpoint(joint: Joint, a: Joint, b: Joint) {
            val pa = points[a] ?: return
            val pb = points[b] ?: return
            points[joint] = Point((pa.x + pb.x) / 2, (pa.y + pb.y) / 2)
            val ca = confidence[a]
            val cb = confidence[b]
            if (ca != null && cb != null) confidence[joint] = minOf(ca, cb)
            val wa = world[a]
            val wb = world[b]
            if (wa != null && wb != null) world[joint] = Point3((wa.x + wb.x) / 2, (wa.y + wb.y) / 2, (wa.z + wb.z) / 2)
        }
        midpoint(Joint.NECK, Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER)
        midpoint(Joint.ROOT, Joint.LEFT_HIP, Joint.RIGHT_HIP)

        return Pose(points, timestamp, imageSize, confidence, world)
    }
}
