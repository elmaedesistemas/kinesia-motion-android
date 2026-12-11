package one.kinesia.motion

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.hypot
import kotlin.math.min

/**
 * Something about how the patient stands in front of the camera that spoils the measurement.
 * The app turns each case into words and voice.
 */
@Serializable
public enum class SetupIssue {
    /** Side-view exercise, but the patient faces the camera: the angle is foreshortened. */
    @SerialName("turnSideways") TURN_SIDEWAYS,
    /** Front-view exercise, but the patient is turned sideways. */
    @SerialName("faceCamera") FACE_CAMERA,
    /** The measured joints are tiny in the image: points jitter more. */
    @SerialName("moveCloser") MOVE_CLOSER,
    /** A measured joint is at the edge of the image and will leave it when moving. */
    @SerialName("stepBack") STEP_BACK;

    /** The name shared with the iOS SDK, e.g. "turnSideways". Use it as a translation key. */
    public val rawValue: String get() = serializer().descriptor.getElementName(ordinal)
}

/** Judges the patient's placement from one pose. Pure and tunable. */
public data class SetupCheck(
    /** Shoulder width ÷ torso length above which a side view counts as facing the camera. */
    val maxSideRatio: Double = 0.45,
    /** Shoulder width ÷ torso length below which a front view counts as turned sideways. */
    val minFrontRatio: Double = 0.35,
    /** Span of the measured joints ÷ the image's shorter side, below which they're too small. */
    val minSpan: Double = 0.15,
    /** Margin (share of the image) a measured joint must keep from the edges. */
    val edgeMargin: Double = 0.03,
) {
    /**
     * The issues seen on this pose. Anything it can't judge (a joint not in view,
     * no image size) is left out rather than guessed.
     */
    public fun issues(pose: Pose, exercise: ExerciseDefinition, side: BodySide): Set<SetupIssue> {
        val issues = mutableSetOf<SetupIssue>()

        shoulderRatio(pose)?.let { ratio ->
            when {
                exercise.view == CameraView.SIDE && ratio > maxSideRatio -> issues += SetupIssue.TURN_SIDEWAYS
                exercise.view == CameraView.FRONT && ratio < minFrontRatio -> issues += SetupIssue.FACE_CAMERA
            }
        }

        // Only the measured limb: a form rule's joint (the hip of "keep your trunk upright") near the
        // edge doesn't spoil the angle, and "step back so your whole limb is in view" would be wrong.
        val points = exercise.primary.joints(side).mapNotNull { pose[it] }
        val size = pose.imageSize
        if (size != null && size.width > 0 && size.height > 0 && points.size > 1) {
            val xs = points.map { it.x }
            val ys = points.map { it.y }
            val span = maxOf(xs.max() - xs.min(), ys.max() - ys.min())
            if (span / min(size.width, size.height) < minSpan) {
                issues += SetupIssue.MOVE_CLOSER
            }

            val mx = size.width * edgeMargin
            val my = size.height * edgeMargin
            val nearEdge = points.any { it.x < mx || it.x > size.width - mx || it.y < my || it.y > size.height - my }
            if (nearEdge) issues += SetupIssue.STEP_BACK
        }

        return issues
    }

    /** How wide the shoulders look next to the torso: ~0.7 facing the camera, ~0.2 sideways. */
    internal fun shoulderRatio(pose: Pose): Double? {
        val left = pose[Joint.LEFT_SHOULDER] ?: return null
        val right = pose[Joint.RIGHT_SHOULDER] ?: return null
        val torso = BodySide.entries.mapNotNull { s ->
            val shoulder = pose[Joint.shoulder(s)] ?: return@mapNotNull null
            val hip = pose[Joint.hip(s)] ?: return@mapNotNull null
            hypot(shoulder.x - hip.x, shoulder.y - hip.y)
        }.maxOrNull()
        if (torso == null || torso <= 0) return null
        return hypot(left.x - right.x, left.y - right.y) / torso
    }
}
