//
//  FaceEngine.kt
//  KinesiaMotion (Android)
//
//  Created by Deiby Mejia Ruiz on 5/12/26.
//
//  Counts facial movements and measures how much each side moves, against the patient's own rest.
//  Same rules as KinesiaMotion for iOS (Face/FaceEngine.swift).
//

package one.kinesia.motion

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One finished facial movement. */
public data class FaceRep(
    /** Largest change from rest on each side, in the movement's units. */
    val left: Double,
    val right: Double,
    /** 0..100: the weaker side's movement as a share of the stronger side's. 100 = both alike. */
    val symmetry: Double,
    /** The side that moved less, null when both moved the same (within [FaceEngine.evenMargin]). */
    val weaker: BodySide?,
    val duration: Double,
    /**
     * A hand was over the face during the rep: the patient helped the weak side. It counts as done, but
     * its numbers aren't the face's own movement, so it stays out of [FaceEngine.averageSymmetry].
     */
    val assisted: Boolean = false,
    /**
     * Guided attempts only: neither side moved past the noise (`movement.low`), so there is no symmetry
     * to tell ([symmetry] is 0, [weaker] null). It is still a result: each side's movement is kept as
     * measured, 0 or below included. It stays out of [FaceEngine.averageSymmetry].
     */
    val isStill: Boolean = false,
    /**
     * What the watched region ([FaceMovement.watches]) did near the movement's peak, graded. null when
     * the detector doesn't give the eye lids and mouth corners.
     */
    val synkinesis: FaceSynkinesis? = null,
    /** [FaceLibrary.eyeClosure] only: how far each eye closed. null for the other movements. */
    val eyeClosure: FaceEyeClosure? = null,
)

/**
 * Timing of guided attempts: the patient moves when told and relaxes when told, and each attempt is
 * measured whatever it reached. For a test, where a weak side that barely moves is the result and not
 * a missed rep.
 */
public data class FaceGuide(
    /** Seconds to move (the instruction is spoken at the start). */
    val move: Double = 4.0,
    /** Seconds to relax before the next attempt. */
    val relax: Double = 3.0,
)

/** What happened on this frame. The app reacts (voice, UI). */
public sealed interface FaceEvent {
    /** The rest was learned: movements count from now on. */
    public data object RestReady : FaceEvent

    /** Guided attempts: move now. The attempt ends with [RepCompleted] after [FaceGuide.move]. */
    public data object AttemptStarted : FaceEvent
    public data class RepCompleted(val rep: FaceRep) : FaceEvent

    /** The head turned or tilted too much (true) or faces the camera again (false). Turned frames are skipped. */
    public data class HeadTurnChanged(val turned: Boolean) : FaceEvent

    /** The face came into view or left it. */
    public data class FaceVisibilityChanged(val visible: Boolean) : FaceEvent

    /** A hand came over the face (true) or left it (false). Reps meanwhile are marked assisted. */
    public data class HandOverFaceChanged(val covered: Boolean) : FaceEvent
}

/**
 * Turns a stream of face frames into movements with a symmetry per side. Pure: no camera, no UI.
 *
 * 1. The first [restFrames] frames facing the camera are the rest; each side is then measured as a
 *    change from it, which cancels each face's natural asymmetry and the detector's per-side bias.
 * 2. A movement starts when either side passes `movement.low` and is over when both are back under it.
 *    It counts when the stronger side passed `movement.high`. With [countedSide], only that side's
 *    movement starts, ends and counts it.
 * 3. Frames with the head turned or tilted are skipped.
 * 4. A rep with a hand over the face at any point is marked assisted.
 * 5. Each rep also reads the part of the face the movement shouldn't move ([FaceSynkinesis]) and, when
 *    closing the eyes, how far each eye closed ([FaceEyeClosure]), against the same rest.
 *
 * With a [guide], step 2 changes: there are no thresholds. Attempts follow the clock (move, relax,
 * move…) and each one keeps each side's largest change from rest, whatever it is: 0 and negative values
 * are results too. An attempt where neither side passed `movement.low` is [FaceRep.isStill].
 */
public class FaceEngine(movement: FaceMovement) {
    public var movement: FaceMovement = movement
        private set

    /** Guided attempts instead of counting by thresholds. Set it before the rest is learned. */
    public var guide: FaceGuide? = null

    /**
     * Counting by thresholds only: the side being trained. A rep starts, ends and counts by this
     * side's movement, so the other side moving alone doesn't count. null = either side (the one that
     * moves more). Guided attempts ignore it: they measure both sides.
     */
    public var countedSide: BodySide? = null

    /** Frames facing the camera that make up the rest (~0.7 s at 30 FPS). */
    public var restFrames: Int = 20
    /** Most head turn (eye spans, see [Face.turn]) before frames are skipped. ~0.12 ≈ 12°. */
    public var maximumTurn: Double = 0.12
    /** Most head tilt (degrees) before frames are skipped. */
    public var maximumTilt: Double = 8.0
    /** Fewest frames in a movement for it to count. */
    public var minimumFrames: Int = 4
    /** Peaks closer than this share of the stronger one have no weaker side. */
    public var evenMargin: Double = 0.1

    public val reps: MutableList<FaceRep> = mutableListOf()
    /** Live change from rest per side (left, right), null before the rest or without a usable frame. */
    public var current: Pair<Double, Double>? = null
        private set
    public var isRestReady: Boolean = false
        private set
    public var isHeadTurned: Boolean = false
        private set
    public var isFaceVisible: Boolean = false
        private set
    public var isHandOverFace: Boolean = false
        private set

    private val restLeft = mutableListOf<Double>()
    private val restRight = mutableListOf<Double>()
    private var rest: Pair<Double, Double>? = null
    private val restExtras = mutableListOf<FaceExtras>()
    private var extrasRest: FaceExtras? = null
    private val samples = mutableListOf<FaceExtraSample>()
    private var inRep = false
    private var repStart = 0.0
    private var peakLeft = 0.0
    private var peakRight = 0.0
    private var frames = 0
    private var assisted = false
    /** Guided: when the next attempt starts (camera time). */
    private var nextAttempt: Double? = null

    /** Mean symmetry of the unassisted reps, null before the first one. */
    public val averageSymmetry: Double?
        get() = reps.filter { !it.assisted && !it.isStill }.takeIf { it.isNotEmpty() }?.let { own -> own.sumOf { it.symmetry } / own.size }

    /** Switch movement. Each movement reads a different signal, so its rest is learned again. */
    public fun configure(movement: FaceMovement) {
        this.movement = movement
        restLeft.clear()
        restRight.clear()
        rest = null
        restExtras.clear()
        extrasRest = null
        isRestReady = false
        nextAttempt = null
        resetRep()
        reps.clear()
        current = null
    }

    public fun reset(): Unit = configure(movement)

    public fun process(frame: FaceFrame): List<FaceEvent> {
        val events = mutableListOf<FaceEvent>()

        val visible = !frame.isEmpty
        if (visible != isFaceVisible) {
            isFaceVisible = visible
            events += FaceEvent.FaceVisibilityChanged(visible)
        }
        if (!visible) {
            current = null
            return events
        }
        if (frame.isHandOverFace != isHandOverFace) {
            isHandOverFace = frame.isHandOverFace
            events += FaceEvent.HandOverFaceChanged(frame.isHandOverFace)
        }

        val turned = abs(Face.turn(frame) ?: 0.0) > maximumTurn || (Face.tilt(frame) ?: 0.0) > maximumTilt
        if (turned != isHeadTurned) {
            isHeadTurned = turned
            events += FaceEvent.HeadTurnChanged(turned)
        }
        val left = movement.signal.value(frame, BodySide.LEFT)
        val right = movement.signal.value(frame, BodySide.RIGHT)
        if (turned || left == null || right == null) {
            current = null
            return events
        }

        val extras = FaceExtras.read(frame)

        // 1. Learn the rest.
        val rest = rest
        if (rest == null) {
            restLeft += left
            restRight += right
            if (extras != null) restExtras += extras
            if (restLeft.size >= restFrames) {
                val l = restLeft.median()
                val r = restRight.median()
                if (l != null && r != null) {
                    this.rest = l to r
                    extrasRest = FaceExtras.median(restExtras)
                    isRestReady = true
                    nextAttempt = frame.timestamp
                    events += FaceEvent.RestReady
                }
            }
            return events
        }

        // 2. Change from rest, per side.
        val dl = left - rest.first
        val dr = right - rest.second
        current = dl to dr
        fun sample() {
            val now = extras ?: return
            val restOf = extrasRest ?: return
            samples += FaceExtraSample(max(dl, dr), now.closing(restOf), now.cornerShift(restOf))
        }
        guide?.let {
            if (inRep || frame.timestamp >= (nextAttempt ?: frame.timestamp)) sample()
            return events + attempt(frame, dl, dr, it)
        }
        val active = when (countedSide) {
            BodySide.LEFT -> dl
            BodySide.RIGHT -> dr
            null -> max(dl, dr)
        }

        // 3. Count.
        if (!inRep && active > movement.low) {
            inRep = true
            repStart = frame.timestamp
        }
        if (!inRep) return events
        sample()
        frames += 1
        if (frame.isHandOverFace) assisted = true
        peakLeft = max(peakLeft, dl)
        peakRight = max(peakRight, dr)

        if (active < movement.low) {
            val stronger = max(peakLeft, peakRight)
            val counted = when (countedSide) {
                BodySide.LEFT -> peakLeft
                BodySide.RIGHT -> peakRight
                null -> stronger
            }
            if (counted >= movement.high && frames >= minimumFrames) {
                val weakerPeak = max(0.0, min(peakLeft, peakRight))
                val weaker = if (stronger - weakerPeak <= evenMargin * stronger) null
                else if (peakLeft < peakRight) BodySide.LEFT else BodySide.RIGHT
                val (synkinesis, closure) = FaceExtraSample.measure(samples, movement, weaker)
                val rep = FaceRep(peakLeft, peakRight, 100 * weakerPeak / stronger, weaker, frame.timestamp - repStart,
                    assisted, synkinesis = synkinesis, eyeClosure = closure)
                reps += rep
                events += FaceEvent.RepCompleted(rep)
            }
            resetRep()
        }
        return events
    }

    /** Guided: start, measure and end attempts by the clock. */
    private fun attempt(frame: FaceFrame, dl: Double, dr: Double, guide: FaceGuide): List<FaceEvent> {
        val events = mutableListOf<FaceEvent>()
        if (!inRep) {
            if (frame.timestamp < (nextAttempt ?: frame.timestamp)) return events
            inRep = true
            repStart = frame.timestamp
            peakLeft = Double.NEGATIVE_INFINITY
            peakRight = Double.NEGATIVE_INFINITY
            events += FaceEvent.AttemptStarted
        }
        frames += 1
        if (frame.isHandOverFace) assisted = true
        peakLeft = max(peakLeft, dl)
        peakRight = max(peakRight, dr)

        val duration = frame.timestamp - repStart
        if (duration < guide.move) return events
        // Too few frames facing the camera (head turned, face lost): measure it again.
        if (frames >= minimumFrames) {
            val base = guidedRep(duration)
            val (synkinesis, closure) = FaceExtraSample.measure(samples, movement, base.weaker)
            val rep = base.copy(synkinesis = synkinesis, eyeClosure = closure)
            reps += rep
            events += FaceEvent.RepCompleted(rep)
        }
        resetRep()
        nextAttempt = frame.timestamp + guide.relax
        return events
    }

    private fun guidedRep(duration: Double): FaceRep {
        val stronger = max(peakLeft, peakRight)
        if (stronger < movement.low) {
            return FaceRep(peakLeft, peakRight, 0.0, null, duration, assisted, isStill = true)
        }
        val weakerPeak = max(0.0, min(peakLeft, peakRight))
        val weaker = if (stronger - weakerPeak <= evenMargin * stronger) null
        else if (peakLeft < peakRight) BodySide.LEFT else BodySide.RIGHT
        return FaceRep(peakLeft, peakRight, min(100.0, 100 * weakerPeak / stronger), weaker, duration, assisted)
    }

    private fun resetRep() {
        inRep = false
        peakLeft = 0.0
        peakRight = 0.0
        frames = 0
        assisted = false
        samples.clear()
    }
}
