//
//  Face.kt
//  KinesiaMotion (Android)
//
//  Created by Deiby Mejia Ruiz on 5/12/26.
//
//  Facial movements: one frame of a face, the Sunnybrook movements and how each side is measured.
//  Same API and thresholds as KinesiaMotion for iOS (Face/FaceFrame.swift, Face/FaceMovement.swift).
//

package one.kinesia.motion

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * One frame of a face. Sides are always the patient's: a provider that sees a mirror image swaps
 * them before handing the frame over.
 *
 * - [points]: face mesh landmarks by MediaPipe Face Mesh index, in pixels, y down. Only the ones
 *   [FaceLandmark.used] lists need to be there.
 * - [blendshapes]: expression coefficients 0..1 by ARKit/MediaPipe name (`mouthSmileLeft`…), where
 *   "Left" is the patient's left.
 * - No points means no face in view.
 */
public data class FaceFrame(
    val points: Map<Int, Point>,
    val blendshapes: Map<String, Double> = emptyMap(),
    val timestamp: Double,
) {
    val isEmpty: Boolean get() = points.isEmpty()

    public operator fun get(index: Int): Point? = points[index]

    /**
     * The same frame with left and right swapped: for a detector that saw a mirror image, whose
     * "left" is the patient's right. Points stay where they are; only their side changes.
     */
    public fun swappingSides(): FaceFrame = FaceFrame(
        points = points.mapKeys { (index, _) -> FaceLandmark.mirror[index] ?: index },
        blendshapes = blendshapes.mapKeys { (name, _) ->
            when {
                name.endsWith("Left") -> name.dropLast(4) + "Right"
                name.endsWith("Right") -> name.dropLast(5) + "Left"
                else -> name
            }
        },
        timestamp = timestamp,
    )
}

/** Live face frames, from a camera or a recording. */
public fun interface FaceProvider {
    /** A fresh, cold flow of face frames. Every collection starts a new stream. */
    public fun faces(): kotlinx.coroutines.flow.Flow<FaceFrame>
}

/** Face mesh indices the SDK reads (MediaPipe Face Mesh numbering, patient's sides). */
public object FaceLandmark {
    public const val LEFT_EYE_OUTER: Int = 263
    public const val RIGHT_EYE_OUTER: Int = 33
    public const val LEFT_EYE_INNER: Int = 362
    public const val RIGHT_EYE_INNER: Int = 133
    public const val LEFT_EYE_TOP: Int = 386
    public const val RIGHT_EYE_TOP: Int = 159
    public const val LEFT_EYE_BOTTOM: Int = 374
    public const val RIGHT_EYE_BOTTOM: Int = 145
    public const val LEFT_BROW: Int = 334
    public const val RIGHT_BROW: Int = 105
    public const val LEFT_MOUTH_CORNER: Int = 291
    public const val RIGHT_MOUTH_CORNER: Int = 61
    public const val LEFT_NOSTRIL: Int = 327
    public const val RIGHT_NOSTRIL: Int = 98
    public const val NOSE_TIP: Int = 1
    public const val UPPER_LIP: Int = 13

    /** Each used index and its counterpart on the other side (nose tip and lip center map to themselves). */
    public val mirror: Map<Int, Int> = listOf(
        LEFT_EYE_OUTER to RIGHT_EYE_OUTER, LEFT_EYE_INNER to RIGHT_EYE_INNER, LEFT_EYE_TOP to RIGHT_EYE_TOP,
        LEFT_EYE_BOTTOM to RIGHT_EYE_BOTTOM, LEFT_BROW to RIGHT_BROW, LEFT_MOUTH_CORNER to RIGHT_MOUTH_CORNER,
        LEFT_NOSTRIL to RIGHT_NOSTRIL,
    ).flatMap { (a, b) -> listOf(a to b, b to a) }.toMap()

    /** Every index the SDK uses, for providers that only want to copy those. */
    public val used: List<Int> = listOf(
        LEFT_EYE_OUTER, RIGHT_EYE_OUTER, LEFT_EYE_INNER, RIGHT_EYE_INNER, LEFT_EYE_TOP, RIGHT_EYE_TOP,
        LEFT_EYE_BOTTOM, RIGHT_EYE_BOTTOM, LEFT_BROW, RIGHT_BROW, LEFT_MOUTH_CORNER, RIGHT_MOUTH_CORNER,
        LEFT_NOSTRIL, RIGHT_NOSTRIL, NOSE_TIP, UPPER_LIP,
    )
}

/** What we read on each side of the face for a movement. */
public sealed interface FaceSignal {
    /** An expression coefficient (0..1), one name per side. */
    public data class Blendshape(val left: String, val right: String) : FaceSignal

    /**
     * A distance that shrinks with the movement, in units of the outer eye-corner distance.
     * Reads as the negated distance, so it grows with the movement too.
     */
    public data class Shrinks(val left: List<Int>, val right: List<Int>) : FaceSignal

    /** The raw value on one side, or null when the frame lacks what it needs. */
    public fun value(frame: FaceFrame, side: BodySide): Double? = when (this) {
        is Blendshape -> frame.blendshapes[if (side == BodySide.LEFT) left else right]
        is Shrinks -> {
            val pair = if (side == BodySide.LEFT) left else right
            val a = pair.getOrNull(0)?.let { frame[it] }
            val b = pair.getOrNull(1)?.let { frame[it] }
            val scale = Face.eyeSpan(frame)
            if (pair.size != 2 || a == null || b == null || scale == null) null
            else -hypot(a.x - b.x, a.y - b.y) / scale
        }
    }
}

/**
 * One facial movement: how to read it and when it counts. A movement starts when either side's
 * change from rest passes [low] and is over when both are back under it; it counts when the
 * stronger side passed [high].
 */
public data class FaceMovement(
    /** Stable id, e.g. "face.smile". Saved in sessions, never rename. */
    val id: String,
    val signal: FaceSignal,
    val low: Double,
    val high: Double,
)

/** The Sunnybrook voluntary movements. Thresholds come from a healthy face on video (5/12/26). */
public object FaceLibrary {
    /** Raise the eyebrows (forehead wrinkle). */
    public val browRaise: FaceMovement =
        FaceMovement("face.browRaise", FaceSignal.Blendshape("browOuterUpLeft", "browOuterUpRight"), 0.15, 0.4)

    /** Close the eyes gently. Read as a change from rest: the blink coefficient has a per-side bias. */
    public val eyeClosure: FaceMovement =
        FaceMovement("face.eyeClosure", FaceSignal.Blendshape("eyeBlinkLeft", "eyeBlinkRight"), 0.15, 0.35)

    /** Smile showing the teeth. */
    public val smile: FaceMovement =
        FaceMovement("face.smile", FaceSignal.Blendshape("mouthSmileLeft", "mouthSmileRight"), 0.15, 0.35)

    /** Wrinkle the nose. `noseSneer` stays near 0 on MediaPipe: read from the nostril rising toward the eye. */
    public val noseWrinkle: FaceMovement = FaceMovement(
        "face.noseWrinkle",
        FaceSignal.Shrinks(
            listOf(FaceLandmark.LEFT_NOSTRIL, FaceLandmark.LEFT_EYE_INNER),
            listOf(FaceLandmark.RIGHT_NOSTRIL, FaceLandmark.RIGHT_EYE_INNER),
        ),
        0.012, 0.03,
    )

    /** Pucker the lips (whistle): each mouth corner moves toward the center of the lip. */
    public val lipPucker: FaceMovement = FaceMovement(
        "face.lipPucker",
        FaceSignal.Shrinks(
            listOf(FaceLandmark.LEFT_MOUTH_CORNER, FaceLandmark.UPPER_LIP),
            listOf(FaceLandmark.RIGHT_MOUTH_CORNER, FaceLandmark.UPPER_LIP),
        ),
        0.012, 0.03,
    )

    public val all: List<FaceMovement> = listOf(browRaise, eyeClosure, smile, noseWrinkle, lipPucker)

    public fun movement(id: String): FaceMovement? = all.firstOrNull { it.id == id }
}

/** Face geometry shared by the measures and the head check. */
public object Face {
    /** Distance between the outer eye corners: the face's own ruler. */
    public fun eyeSpan(frame: FaceFrame): Double? {
        val left = frame[FaceLandmark.LEFT_EYE_OUTER] ?: return null
        val right = frame[FaceLandmark.RIGHT_EYE_OUTER] ?: return null
        val span = hypot(left.x - right.x, left.y - right.y)
        return if (span > 0) span else null
    }

    /** Head turn (yaw): the nose tip's offset from the eye corners' midpoint, in eye spans. 0 facing the camera. */
    public fun turn(frame: FaceFrame): Double? {
        val left = frame[FaceLandmark.LEFT_EYE_OUTER] ?: return null
        val right = frame[FaceLandmark.RIGHT_EYE_OUTER] ?: return null
        val nose = frame[FaceLandmark.NOSE_TIP] ?: return null
        val span = eyeSpan(frame) ?: return null
        val axis = if (left.x - right.x >= 0) 1.0 else -1.0
        return axis * (nose.x - (left.x + right.x) / 2) / span
    }

    /** Head tilt (roll): the eye line against level, in degrees, 0 when level. */
    public fun tilt(frame: FaceFrame): Double? {
        val left = frame[FaceLandmark.LEFT_EYE_OUTER] ?: return null
        val right = frame[FaceLandmark.RIGHT_EYE_OUTER] ?: return null
        val dx = abs(left.x - right.x)
        val dy = abs(left.y - right.y)
        if (dx + dy <= 0) return null
        return Math.toDegrees(atan2(dy, dx))
    }
}
