package one.kinesia.motion

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What went wrong with the form. The app turns each case into words and voice. */
@Serializable
public enum class FormFeedback {
    @SerialName("keepUpperArmStill") KEEP_UPPER_ARM_STILL,
    @SerialName("keepThighStill") KEEP_THIGH_STILL,
    @SerialName("keepElbowStraight") KEEP_ELBOW_STRAIGHT,
    @SerialName("keepTrunkUpright") KEEP_TRUNK_UPRIGHT,
    @SerialName("keepShouldersLevel") KEEP_SHOULDERS_LEVEL,
    @SerialName("keepKneeStraight") KEEP_KNEE_STRAIGHT,
    @SerialName("keepHipsLevel") KEEP_HIPS_LEVEL;

    /** The name shared with the iOS SDK, e.g. "keepUpperArmStill". Use it as a translation key. */
    public val rawValue: String get() = serializer().descriptor.getElementName(ordinal)
}

/** A condition that must hold while a rep is in progress. */
@Serializable
public data class FormRule(
    val feedback: FormFeedback,
    val measure: Measure,
    @Serializable(with = RangeSerializer::class)
    val allowed: ClosedFloatingPointRange<Double>,
) {
    /**
     * null when the joints aren't visible or the detector isn't sure of them (below [minConfidence]):
     * we don't punish what we can't see. A fast arm blurs the wrist, and a wrist guessed in the
     * wrong place reads as a bent elbow.
     */
    internal fun isBroken(pose: Pose, side: BodySide, space: MeasureSpace? = null, minConfidence: Double = 0.0): Boolean? {
        val confidence = pose.confidence(measure.joints(side))
        if (confidence != null && confidence < minConfidence) return null
        val value = measure.value(pose, side, preferring = space) ?: return null
        return value !in allowed
    }
}
