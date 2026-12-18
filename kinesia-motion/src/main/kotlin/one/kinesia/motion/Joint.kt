package one.kinesia.motion

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The patient's anatomical side (their real left/right, never the mirrored one). */
@Serializable
public enum class BodySide {
    @SerialName("left") LEFT,
    @SerialName("right") RIGHT;

    public val opposite: BodySide get() = if (this == LEFT) RIGHT else LEFT

    /** The name used in JSON and shared with the iOS SDK: "left" or "right". */
    public val rawValue: String get() = serializer().descriptor.getElementName(ordinal)
}

/**
 * The 19 landmarks a 2D body-pose detector gives us, plus the heel and the tip of the foot,
 * which only some detectors see (MediaPipe does), and the big and small toe, which only a foot
 * detector sees (RTMPose with Halpe's 26 points, see [RTMPoseFoot]).
 */
public enum class Joint {
    NOSE, LEFT_EYE, RIGHT_EYE, LEFT_EAR, RIGHT_EAR, NECK,
    LEFT_SHOULDER, RIGHT_SHOULDER, LEFT_ELBOW, RIGHT_ELBOW, LEFT_WRIST, RIGHT_WRIST,
    ROOT, LEFT_HIP, RIGHT_HIP, LEFT_KNEE, RIGHT_KNEE, LEFT_ANKLE, RIGHT_ANKLE,
    LEFT_HEEL, RIGHT_HEEL, LEFT_TOE, RIGHT_TOE,
    LEFT_BIG_TOE, RIGHT_BIG_TOE, LEFT_SMALL_TOE, RIGHT_SMALL_TOE;

    /** Same landmark on the other side. Midline joints stay the same. */
    public val mirrored: Joint
        get() = when (this) {
            LEFT_EYE -> RIGHT_EYE
            RIGHT_EYE -> LEFT_EYE
            LEFT_EAR -> RIGHT_EAR
            RIGHT_EAR -> LEFT_EAR
            LEFT_SHOULDER -> RIGHT_SHOULDER
            RIGHT_SHOULDER -> LEFT_SHOULDER
            LEFT_ELBOW -> RIGHT_ELBOW
            RIGHT_ELBOW -> LEFT_ELBOW
            LEFT_WRIST -> RIGHT_WRIST
            RIGHT_WRIST -> LEFT_WRIST
            LEFT_HIP -> RIGHT_HIP
            RIGHT_HIP -> LEFT_HIP
            LEFT_KNEE -> RIGHT_KNEE
            RIGHT_KNEE -> LEFT_KNEE
            LEFT_ANKLE -> RIGHT_ANKLE
            RIGHT_ANKLE -> LEFT_ANKLE
            LEFT_HEEL -> RIGHT_HEEL
            RIGHT_HEEL -> LEFT_HEEL
            LEFT_TOE -> RIGHT_TOE
            RIGHT_TOE -> LEFT_TOE
            LEFT_BIG_TOE -> RIGHT_BIG_TOE
            RIGHT_BIG_TOE -> LEFT_BIG_TOE
            LEFT_SMALL_TOE -> RIGHT_SMALL_TOE
            RIGHT_SMALL_TOE -> LEFT_SMALL_TOE
            NOSE, NECK, ROOT -> this
        }

    public companion object {
        public fun eye(side: BodySide): Joint = if (side == BodySide.LEFT) LEFT_EYE else RIGHT_EYE
        public fun ear(side: BodySide): Joint = if (side == BodySide.LEFT) LEFT_EAR else RIGHT_EAR
        public fun shoulder(side: BodySide): Joint = if (side == BodySide.LEFT) LEFT_SHOULDER else RIGHT_SHOULDER
        public fun elbow(side: BodySide): Joint = if (side == BodySide.LEFT) LEFT_ELBOW else RIGHT_ELBOW
        public fun wrist(side: BodySide): Joint = if (side == BodySide.LEFT) LEFT_WRIST else RIGHT_WRIST
        public fun hip(side: BodySide): Joint = if (side == BodySide.LEFT) LEFT_HIP else RIGHT_HIP
        public fun knee(side: BodySide): Joint = if (side == BodySide.LEFT) LEFT_KNEE else RIGHT_KNEE
        public fun ankle(side: BodySide): Joint = if (side == BodySide.LEFT) LEFT_ANKLE else RIGHT_ANKLE
        public fun heel(side: BodySide): Joint = if (side == BodySide.LEFT) LEFT_HEEL else RIGHT_HEEL
        public fun toe(side: BodySide): Joint = if (side == BodySide.LEFT) LEFT_TOE else RIGHT_TOE
        public fun bigToe(side: BodySide): Joint = if (side == BodySide.LEFT) LEFT_BIG_TOE else RIGHT_BIG_TOE
        public fun smallToe(side: BodySide): Joint = if (side == BodySide.LEFT) LEFT_SMALL_TOE else RIGHT_SMALL_TOE
    }
}
