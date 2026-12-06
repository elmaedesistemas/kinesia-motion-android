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
)

/** What happened on this frame. The app reacts (voice, UI). */
public sealed interface FaceEvent {
    /** The rest was learned: movements count from now on. */
    public data object RestReady : FaceEvent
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
 *    It counts when the stronger side passed `movement.high`.
 * 3. Frames with the head turned or tilted are skipped.
 * 4. A rep with a hand over the face at any point is marked assisted.
 */
public class FaceEngine(movement: FaceMovement) {
    public var movement: FaceMovement = movement
        private set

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
    private var inRep = false
    private var repStart = 0.0
    private var peakLeft = 0.0
    private var peakRight = 0.0
    private var frames = 0
    private var assisted = false

    /** Mean symmetry of the unassisted reps, null before the first one. */
    public val averageSymmetry: Double?
        get() = reps.filter { !it.assisted }.takeIf { it.isNotEmpty() }?.let { own -> own.sumOf { it.symmetry } / own.size }

    /** Switch movement. Each movement reads a different signal, so its rest is learned again. */
    public fun configure(movement: FaceMovement) {
        this.movement = movement
        restLeft.clear()
        restRight.clear()
        rest = null
        isRestReady = false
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

        // 1. Learn the rest.
        val rest = rest
        if (rest == null) {
            restLeft += left
            restRight += right
            if (restLeft.size >= restFrames) {
                val l = restLeft.median()
                val r = restRight.median()
                if (l != null && r != null) {
                    this.rest = l to r
                    isRestReady = true
                    events += FaceEvent.RestReady
                }
            }
            return events
        }

        // 2. Change from rest, per side.
        val dl = left - rest.first
        val dr = right - rest.second
        current = dl to dr
        val active = max(dl, dr)

        // 3. Count.
        if (!inRep && active > movement.low) {
            inRep = true
            repStart = frame.timestamp
        }
        if (!inRep) return events
        frames += 1
        if (frame.isHandOverFace) assisted = true
        peakLeft = max(peakLeft, dl)
        peakRight = max(peakRight, dr)

        if (active < movement.low) {
            val stronger = max(peakLeft, peakRight)
            if (stronger >= movement.high && frames >= minimumFrames) {
                val weakerPeak = max(0.0, min(peakLeft, peakRight))
                val weaker = if (stronger - weakerPeak <= evenMargin * stronger) null
                else if (peakLeft < peakRight) BodySide.LEFT else BodySide.RIGHT
                val rep = FaceRep(peakLeft, peakRight, 100 * weakerPeak / stronger, weaker, frame.timestamp - repStart, assisted)
                reps += rep
                events += FaceEvent.RepCompleted(rep)
            }
            resetRep()
        }
        return events
    }

    private fun resetRep() {
        inRep = false
        peakLeft = 0.0
        peakRight = 0.0
        frames = 0
        assisted = false
    }
}
