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
 * - [mesh]: every mesh point (0..477) as the detector saw it, for drawing a mask. Never swapped:
 *   it stays in the image's own sides. Empty when the provider doesn't give it. The engine ignores it.
 * - [imageSize]: size of the image the points are in, so a mask can be placed over the preview.
 * - No points means no face in view.
 */
public data class FaceFrame(
    val points: Map<Int, Point>,
    val blendshapes: Map<String, Double> = emptyMap(),
    val timestamp: Double,
    /**
     * A hand covers part of the face (the patient helping the weak side with a finger, as physios
     * often ask). The face detector still guesses the hidden points, so reps done like this are
     * marked assisted and left out of the symmetry. Providers that can't tell leave it false.
     */
    val isHandOverFace: Boolean = false,
    val mesh: Map<Int, Point> = emptyMap(),
    val imageSize: Size? = null,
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
        isHandOverFace = isHandOverFace,
        mesh = mesh,
        imageSize = imageSize,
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

    /**
     * A point moving toward the face's midline (the perpendicular bisector of the outer eye corners),
     * in eye spans. Reads as the negated distance, so it grows as the point moves in. Unlike [Shrinks]
     * against a point that moves too (the lip center), the midline stays put: in facial palsy the
     * healthy side pushes the lips across, and a moving reference credited the weak side.
     */
    public data class TowardMidline(val left: Int, val right: Int) : FaceSignal

    /**
     * A point rising toward the eye line (through the outer eye corners), in eye spans. Reads as the
     * negated distance below the line. Squinting barely moves the outer corners.
     */
    public data class TowardEyeLine(val left: Int, val right: Int) : FaceSignal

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
        is TowardMidline -> {
            val point = frame[if (side == BodySide.LEFT) left else right]
            val axes = Face.axes(frame)
            if (point == null || axes == null) null else -abs(axes.across(point))
        }
        is TowardEyeLine -> {
            val point = frame[if (side == BodySide.LEFT) left else right]
            val axes = Face.axes(frame)
            if (point == null || axes == null) null else -abs(axes.down(point))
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

    /** Close the eyes (tightly, as the physio's sheet asks). Read as a change from rest: the blink coefficient has a per-side bias. */
    public val eyeClosure: FaceMovement =
        FaceMovement("face.eyeClosure", FaceSignal.Blendshape("eyeBlinkLeft", "eyeBlinkRight"), 0.15, 0.35)

    /** Smile showing the teeth. */
    public val smile: FaceMovement =
        FaceMovement("face.smile", FaceSignal.Blendshape("mouthSmileLeft", "mouthSmileRight"), 0.15, 0.35)

    /**
     * Wrinkle the nose. `noseSneer` stays near 0 on MediaPipe: read from the nostril rising toward the
     * eye line. Thresholds sit well above the point noise (~0.007 eye spans on a patient video, 5/12/26),
     * which used to count noise as reps.
     */
    public val noseWrinkle: FaceMovement = FaceMovement(
        "face.noseWrinkle",
        FaceSignal.TowardEyeLine(FaceLandmark.LEFT_NOSTRIL, FaceLandmark.RIGHT_NOSTRIL),
        0.02, 0.04,
    )

    /**
     * Pucker the lips (whistle): each mouth corner moves toward the face's midline. With a facial palsy
     * the weak corner stays put or is pushed out by the healthy side (patient video, 5/12/26).
     */
    public val lipPucker: FaceMovement = FaceMovement(
        "face.lipPucker",
        FaceSignal.TowardMidline(FaceLandmark.LEFT_MOUTH_CORNER, FaceLandmark.RIGHT_MOUTH_CORNER),
        0.015, 0.03,
    )

    // The rest of a Bell's palsy home sheet (physio's sheet, 5/12/26), read from MediaPipe's per-side
    // expression coefficients. Thresholds are provisional: set above the resting noise of a patient
    // video, not yet checked against a healthy face doing each one. Same as KinesiaMotion for iOS 0.9.0.

    /** Frown: pull the eyebrows down and together. */
    public val browDown: FaceMovement =
        FaceMovement("face.browDown", FaceSignal.Blendshape("browDownLeft", "browDownRight"), 0.15, 0.35)

    /** Raise the upper lip, showing the upper teeth. */
    public val upperLipRaise: FaceMovement =
        FaceMovement("face.upperLipRaise", FaceSignal.Blendshape("mouthUpperUpLeft", "mouthUpperUpRight"), 0.15, 0.35)

    /** Smile with the lips closed. Same coefficient as [smile], kept apart so the physio sees each. */
    public val closedSmile: FaceMovement =
        FaceMovement("face.closedSmile", FaceSignal.Blendshape("mouthSmileLeft", "mouthSmileRight"), 0.12, 0.3)

    /** Show the lower teeth: pull the lower lip down. */
    public val lowerLipDown: FaceMovement =
        FaceMovement("face.lowerLipDown", FaceSignal.Blendshape("mouthLowerDownLeft", "mouthLowerDownRight"), 0.15, 0.35)

    /** Pout: turn the mouth corners down. */
    public val pout: FaceMovement =
        FaceMovement("face.pout", FaceSignal.Blendshape("mouthFrownLeft", "mouthFrownRight"), 0.1, 0.25)

    /** Press the lips together. */
    public val lipPress: FaceMovement =
        FaceMovement("face.lipPress", FaceSignal.Blendshape("mouthPressLeft", "mouthPressRight"), 0.1, 0.25)

    /** In session order: top of the face to the bottom. */
    public val all: List<FaceMovement> = listOf(
        browRaise, browDown, eyeClosure, noseWrinkle, smile, closedSmile,
        upperLipRaise, lowerLipDown, pout, lipPucker, lipPress,
    )

    public fun movement(id: String): FaceMovement? = all.firstOrNull { it.id == id }
}

/** Face geometry shared by the measures and the head check. */
public object Face {
    /**
     * The face's own axes: origin between the outer eye corners, `across` along the eye line (positive
     * toward the patient's left eye), `down` perpendicular to it, both in eye spans. Head roll and
     * camera distance cancel out.
     */
    public class Axes internal constructor(
        private val originX: Double,
        private val originY: Double,
        private val ux: Double,
        private val uy: Double,
        private val span: Double,
    ) {
        /** Signed distance from the midline, in eye spans. */
        public fun across(point: Point): Double = ((point.x - originX) * ux + (point.y - originY) * uy) / span

        /** Signed distance from the eye line, in eye spans. */
        public fun down(point: Point): Double = (-(point.x - originX) * uy + (point.y - originY) * ux) / span
    }

    public fun axes(frame: FaceFrame): Axes? {
        val left = frame[FaceLandmark.LEFT_EYE_OUTER] ?: return null
        val right = frame[FaceLandmark.RIGHT_EYE_OUTER] ?: return null
        val span = eyeSpan(frame) ?: return null
        return Axes((left.x + right.x) / 2, (left.y + right.y) / 2, (left.x - right.x) / span, (left.y - right.y) / span, span)
    }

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
