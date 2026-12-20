//
//  FaceSynkinesis.kt
//  KinesiaMotion (Android)
//
//  Created by Deiby Mejia Ruiz on 20/12/26.
//
//  Synkinesis (a part of the face moving along with another, unwanted) and how far each eye closes.
//  Same rules as KinesiaMotion for iOS (Face/FaceSynkinesis.swift).
//

package one.kinesia.motion

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** The part of the face watched for movement that wasn't asked for. */
public enum class FaceRegion(public val rawValue: String) {
    /** The eye narrows or closes (oral-ocular synkinesis: the eye closes when smiling or puckering). */
    EYE("eye"),

    /** The mouth corner moves (ocular-oral synkinesis: the mouth pulls when closing the eyes or moving the brows). */
    MOUTH("mouth");

    public companion object {
        public fun of(rawValue: String?): FaceRegion? = entries.firstOrNull { it.rawValue == rawValue }
    }
}

/**
 * Where synkinesis shows during this movement: the mouth for the brow and eye movements, the eye for the
 * nose and mouth ones, as the Sunnybrook scale grades it.
 */
public val FaceMovement.watches: FaceRegion
    get() = when (id) {
        FaceLibrary.browRaise.id, FaceLibrary.browDown.id, FaceLibrary.eyeClosure.id -> FaceRegion.MOUTH
        else -> FaceRegion.EYE
    }

/**
 * Movement of the watched region during one rep or attempt, per side.
 *
 * - Eye: how much of the rest opening closed, 0..1 (0.3 = the eye closed 30%).
 * - Mouth: how far the mouth corner moved from rest, in eye spans.
 *
 * Both are read while the movement is near its peak (the median of those frames, so a blink doesn't
 * count). Only the side that didn't move more in the movement itself is graded: in a fresh palsy the
 * healthy side's eye narrows with its own strong smile, which is normal; in synkinesis the weak side's
 * eye closes while its smile stays small.
 */
public data class FaceSynkinesis(
    val region: FaceRegion,
    val left: Double,
    val right: Double,
    /** The side with the unwanted movement, null when none. */
    val side: BodySide?,
    /** 0 none, 1 mild, 2 moderate, 3 severe, as the Sunnybrook synkinesis grades. Provisional cutoffs. */
    val grade: Int,
) {
    public companion object {
        /**
         * How much more the graded side moved than the other, where grades 1, 2 and 3 start. Provisional:
         * above the point noise (~0.007 eye spans, 5/12/26) and the blink noise; not yet checked with a physio.
         */
        public fun cutoffs(region: FaceRegion): List<Double> = when (region) {
            FaceRegion.EYE -> listOf(0.1, 0.2, 0.35)
            FaceRegion.MOUTH -> listOf(0.015, 0.03, 0.06)
        }

        /** Grades one rep. [weaker] is the side that moved less in the movement itself (null = both alike). */
        public fun grade(region: FaceRegion, left: Double, right: Double, weaker: BodySide?): FaceSynkinesis {
            val side = if (left >= right) BodySide.LEFT else BodySide.RIGHT
            val excess = abs(left - right)
            // The side that moved more in the movement can't be graded (see above).
            val allowed = weaker == null || weaker == side
            val grade = if (allowed) cutoffs(region).count { excess >= it } else 0
            return FaceSynkinesis(region, left, right, if (grade > 0) side else null, grade)
        }

        /**
         * One value for a movement from its reps (assisted ones left out): the median of each side and of
         * the grades, so one odd attempt doesn't decide it. null without reps that measured it.
         */
        public fun summary(reps: List<FaceRep>): FaceSynkinesis? {
            val measured = reps.filter { !it.assisted }.mapNotNull { it.synkinesis }
            val first = measured.firstOrNull() ?: return null
            val left = measured.map { it.left }.median() ?: return null
            val right = measured.map { it.right }.median() ?: return null
            val grade = floor(measured.map { it.grade.toDouble() }.median() ?: return null).toInt()
            val sides = measured.mapNotNull { it.side }
            val lefts = sides.count { it == BodySide.LEFT }
            val side = if (grade == 0 || sides.isEmpty()) null
            else if (lefts * 2 >= sides.size) BodySide.LEFT else BodySide.RIGHT
            return FaceSynkinesis(first.region, left, right, side, grade)
        }
    }
}

/**
 * How far each eye closed when asked to close them ([FaceLibrary.eyeClosure]).
 *
 * In facial palsy the weak eye may not close all the way (lagophthalmos): the cornea dries and the physio
 * needs to know. Each side is the share of its rest opening that closed, 0..100, read near the movement's
 * peak. Closed points never quite touch on the detector, so the healthy eye is the yardstick: a side is
 * incomplete when it closed [INCOMPLETE_GAP] points less than the other.
 */
public data class FaceEyeClosure(val left: Double, val right: Double) {
    /** The eye that doesn't close all the way, null when both close alike. */
    val incomplete: BodySide?
        get() = if (abs(left - right) < INCOMPLETE_GAP) null else if (left < right) BodySide.LEFT else BodySide.RIGHT

    public companion object {
        /** Points less than the other eye from which a side counts as not closing. Provisional. */
        public const val INCOMPLETE_GAP: Double = 15.0

        /** The median of each side over the reps (assisted ones left out), null without reps that measured it. */
        public fun summary(reps: List<FaceRep>): FaceEyeClosure? {
            val measured = reps.filter { !it.assisted }.mapNotNull { it.eyeClosure }
            val left = measured.map { it.left }.median() ?: return null
            val right = measured.map { it.right }.median() ?: return null
            return FaceEyeClosure(left, right)
        }
    }
}

/** What the face does outside the movement being measured, on one frame. */
internal data class FaceExtras(
    /** Eye opening (lid to lid over the eye's width) per side. */
    val openLeft: Double,
    val openRight: Double,
    /** Mouth corners in the face's own axes (eye spans): head roll and distance cancel out. */
    val cornerLeft: Point,
    val cornerRight: Point,
) {
    /** Share of the rest opening that closed, per side (0 = as at rest, 1 = shut; never below 0). */
    fun closing(rest: FaceExtras): Pair<Double, Double> = Pair(
        if (rest.openLeft > 0) max(0.0, 1 - openLeft / rest.openLeft) else 0.0,
        if (rest.openRight > 0) max(0.0, 1 - openRight / rest.openRight) else 0.0,
    )

    /** How far each mouth corner is from where it rested, in eye spans. */
    fun cornerShift(rest: FaceExtras): Pair<Double, Double> = Pair(
        hypot(cornerLeft.x - rest.cornerLeft.x, cornerLeft.y - rest.cornerLeft.y),
        hypot(cornerRight.x - rest.cornerRight.x, cornerRight.y - rest.cornerRight.y),
    )

    companion object {
        fun read(frame: FaceFrame): FaceExtras? {
            val axes = Face.axes(frame) ?: return null
            val openLeft = opening(frame, FaceLandmark.LEFT_EYE_TOP, FaceLandmark.LEFT_EYE_BOTTOM,
                FaceLandmark.LEFT_EYE_INNER, FaceLandmark.LEFT_EYE_OUTER) ?: return null
            val openRight = opening(frame, FaceLandmark.RIGHT_EYE_TOP, FaceLandmark.RIGHT_EYE_BOTTOM,
                FaceLandmark.RIGHT_EYE_INNER, FaceLandmark.RIGHT_EYE_OUTER) ?: return null
            val left = frame[FaceLandmark.LEFT_MOUTH_CORNER] ?: return null
            val right = frame[FaceLandmark.RIGHT_MOUTH_CORNER] ?: return null
            return FaceExtras(openLeft, openRight, Point(axes.across(left), axes.down(left)),
                Point(axes.across(right), axes.down(right)))
        }

        private fun opening(frame: FaceFrame, top: Int, bottom: Int, inner: Int, outer: Int): Double? {
            val t = frame[top] ?: return null
            val b = frame[bottom] ?: return null
            val i = frame[inner] ?: return null
            val o = frame[outer] ?: return null
            val width = hypot(i.x - o.x, i.y - o.y)
            return if (width > 0) hypot(t.x - b.x, t.y - b.y) / width else null
        }

        /** The rest: the median of each value. */
        fun median(all: List<FaceExtras>): FaceExtras? {
            val ol = all.map { it.openLeft }.median() ?: return null
            val or = all.map { it.openRight }.median() ?: return null
            val lx = all.map { it.cornerLeft.x }.median() ?: return null
            val ly = all.map { it.cornerLeft.y }.median() ?: return null
            val rx = all.map { it.cornerRight.x }.median() ?: return null
            val ry = all.map { it.cornerRight.y }.median() ?: return null
            return FaceExtras(ol, or, Point(lx, ly), Point(rx, ry))
        }
    }
}

/** One frame of a rep, kept to read the extras near the movement's peak. */
internal data class FaceExtraSample(
    /** The movement's own size on this frame (the larger side's change from rest). */
    val activity: Double,
    val closing: Pair<Double, Double>,
    val shift: Pair<Double, Double>,
) {
    companion object {
        /** Frames at or above this share of the rep's peak activity are "near the peak". */
        const val NEAR_PEAK: Double = 0.7

        /** Synkinesis and eye closure of a rep from its samples. */
        fun measure(samples: List<FaceExtraSample>, movement: FaceMovement,
                    weaker: BodySide?): Pair<FaceSynkinesis?, FaceEyeClosure?> {
            val peak = samples.maxOfOrNull { it.activity } ?: return null to null
            if (peak <= 0) return null to null
            val top = samples.filter { it.activity >= NEAR_PEAK * peak }
            if (top.isEmpty()) return null to null
            val region = movement.watches
            val lefts = top.map { if (region == FaceRegion.EYE) it.closing.first else it.shift.first }
            val rights = top.map { if (region == FaceRegion.EYE) it.closing.second else it.shift.second }
            val l = lefts.median()
            val r = rights.median()
            val synkinesis = if (l != null && r != null) FaceSynkinesis.grade(region, l, r, weaker) else null
            var closure: FaceEyeClosure? = null
            if (movement.id == FaceLibrary.eyeClosure.id) {
                val cl = top.map { it.closing.first }.median()
                val cr = top.map { it.closing.second }.median()
                if (cl != null && cr != null) closure = FaceEyeClosure(min(100.0, 100 * cl), min(100.0, 100 * cr))
            }
            return synkinesis to closure
        }
    }
}
