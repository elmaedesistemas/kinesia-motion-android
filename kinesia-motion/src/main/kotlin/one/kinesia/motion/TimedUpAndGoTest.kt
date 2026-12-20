//
//  TimedUpAndGoTest.kt
//  KinesiaMotion (Android)
//
//  Created by Deiby Mejia Ruiz on 20/12/26.
//
//  The Timed Up and Go test (CDC STEADI): from "go", the patient stands up from a chair, walks 3 m at their
//  usual pace, turns, walks back and sits down. Seen from the side, like the chair stand test: the thigh's
//  angle from vertical says seated or standing. The clock stops by itself when the patient is seated again;
//  in between they may leave the image. Same thresholds and rules as TimedUpAndGoTest.swift.
//

package one.kinesia.motion

import kotlinx.serialization.Serializable

/**
 * Times one Timed Up and Go. No camera, no UI.
 *
 * Flow: feed every pose to [process]. Once the patient has sat still for [settleTime], [isReady] turns true;
 * then [start] (on the app's "go") starts the clock. It finishes by itself when the patient sits down again
 * after being up at least [minimumUp], or after [timeLimit]; [stop] ends it by hand.
 */
public class TimedUpAndGoTest(
    /** Thigh from vertical at or above which the patient is seated. */
    public val seatedAngle: Double = 60.0,
    /** Thigh from vertical at or below which the patient is standing. */
    public val standingAngle: Double = 25.0,
    /** Knee flexion at or below which the knee is straight enough to call it standing. */
    public val straightKnee: Double = 30.0,
    /** Seconds seated and still before the test is ready. */
    public val settleTime: Double = 0.5,
    /** Seconds the patient must be up before sitting ends the test, so a rise and sit back doesn't. */
    public val minimumUp: Double = 2.0,
    /** Seconds seated at the end before the test calls it done. The time stops when the sitting began. */
    public val seatedHold: Double = 0.4,
    /** The test ends by itself after this, unfinished. */
    public val timeLimit: Double = 120.0,
    /** EMA factor for the angles. 1 = no smoothing. */
    public val smoothing: Double = 0.5,
) {
    public sealed interface Phase {
        /** Getting into the chair; the clock hasn't started. */
        public data object Waiting : Phase
        /** Timing. [elapsed] in seconds. */
        public data class Running(val elapsed: Double) : Phase
        public data class Finished(val result: TimedUpAndGoResult) : Phase
    }

    public sealed interface Event {
        /** The patient sat down and stayed still: the test can start. */
        public data object Ready : Event
        /** The patient is up. [after] = seconds since "go". */
        public data class StoodUp(val after: Double) : Event
        public data class Finished(val result: TimedUpAndGoResult) : Event
    }

    public var phase: Phase = Phase.Waiting
        private set
    public var posture: ChairStandTest.Posture? = null
        private set
    /** Smoothed thigh angle from vertical. null until the hip and knee are seen. */
    public var thighAngle: Double? = null
        private set
    /** Smoothed knee flexion. null when the ankle isn't seen. */
    public var kneeFlexion: Double? = null
        private set
    /** The side the angles come from on the last frame. */
    public var side: BodySide? = null
        private set

    private var seatedSince: Double? = null
    private var announcedReady = false
    private var startTime: Double? = null
    private var stoodAt: Double? = null
    /** The last moment the patient was seen standing (walking back to the chair). */
    private var lastStanding: Double? = null
    private var runningFrames = 0
    private var seenFrames = 0

    public val isReady: Boolean get() = phase == Phase.Waiting && announcedReady && posture == ChairStandTest.Posture.SEATED

    public val isRunning: Boolean get() = phase is Phase.Running

    /** The patient has stood up since "go". */
    public val hasStoodUp: Boolean get() = stoodAt != null

    public fun process(pose: Pose): List<Event> {
        val events = mutableListOf<Event>()
        val reading = SeatedReading.read(pose)
        if (isRunning) runningFrames++

        if (reading != null) {
            side = reading.side
            thighAngle = thighAngle?.let { it + smoothing * (reading.thigh - it) } ?: reading.thigh
            kneeFlexion = reading.knee?.let { knee -> kneeFlexion?.let { it + smoothing * (knee - it) } ?: knee }
            if (isRunning) seenFrames++
            events += updatePosture(pose.timestamp)
        }

        when (phase) {
            Phase.Waiting -> {
                val since = seatedSince
                if (posture == ChairStandTest.Posture.SEATED && since != null && pose.timestamp - since >= settleTime && !announcedReady) {
                    announcedReady = true
                    events += Event.Ready
                } else if (posture != ChairStandTest.Posture.SEATED && announcedReady) {
                    announcedReady = false
                }
            }
            is Phase.Running -> {
                val start = startTime
                if (start != null) {
                    val elapsed = pose.timestamp - start
                    val stood = stoodAt
                    val since = seatedSince
                    if (stood != null && since != null && posture == ChairStandTest.Posture.SEATED && since - stood >= minimumUp &&
                        pose.timestamp - since >= seatedHold
                    ) {
                        events += Event.Finished(finish(since, byHand = false))
                    } else if (elapsed >= timeLimit) {
                        events += Event.Finished(finish(start + timeLimit, byHand = false))
                    } else {
                        phase = Phase.Running(elapsed)
                    }
                }
            }
            is Phase.Finished -> Unit
        }
        return events
    }

    /** Starts the clock on "go". Does nothing unless the patient is ready (seated and still). */
    public fun start(time: Double): Boolean {
        if (!isReady) return false
        startTime = time
        stoodAt = null
        lastStanding = null
        runningFrames = 0
        seenFrames = 0
        phase = Phase.Running(0.0)
        return true
    }

    /** Ends the test by hand (the patient sat down out of view, or the app closes). Returns the time so far. */
    public fun stop(time: Double): TimedUpAndGoResult? {
        val start = startTime
        if (!isRunning || start == null) return null
        return finish(minOf(time, start + timeLimit), byHand = true)
    }

    /** Back to waiting, for another try. */
    public fun reset() {
        phase = Phase.Waiting
        posture = null
        thighAngle = null
        kneeFlexion = null
        side = null
        seatedSince = null
        announcedReady = false
        startTime = null
        stoodAt = null
        lastStanding = null
        runningFrames = 0
        seenFrames = 0
    }

    private fun updatePosture(time: Double): List<Event> {
        val thigh = thighAngle ?: return emptyList()
        val kneeStraight = kneeFlexion?.let { it <= straightKnee } ?: true
        val previous = posture

        posture = when {
            thigh >= seatedAngle -> ChairStandTest.Posture.SEATED
            thigh <= standingAngle && kneeStraight -> ChairStandTest.Posture.STANDING
            posture == ChairStandTest.Posture.SEATED || posture == null -> ChairStandTest.Posture.RISING
            else -> posture
        }

        if (posture == ChairStandTest.Posture.SEATED) {
            if (previous != ChairStandTest.Posture.SEATED) seatedSince = time
        } else {
            seatedSince = null
        }

        val start = startTime
        if (!isRunning || start == null) return emptyList()
        if (posture == ChairStandTest.Posture.STANDING) lastStanding = time
        if (posture != ChairStandTest.Posture.STANDING || stoodAt != null) return emptyList()
        stoodAt = time
        return listOf(Event.StoodUp(time - start))
    }

    private fun finish(end: Double, byHand: Boolean): TimedUpAndGoResult {
        val start = startTime ?: end
        val sat = !byHand && stoodAt != null && posture == ChairStandTest.Posture.SEATED
        val result = TimedUpAndGoResult(
            seconds = end - start,
            riseSeconds = stoodAt?.let { it - start },
            sitSeconds = if (sat) lastStanding?.let { maxOf(0.0, end - it) } else null,
            endedByHand = byHand,
            reachedTimeLimit = !byHand && !sat,
            trackedShare = if (runningFrames > 0) seenFrames.toDouble() / runningFrames else 0.0,
        )
        phase = Phase.Finished(result)
        return result
    }

    public companion object {
        /** Joints the test reads, for one side. */
        public fun joints(side: BodySide): List<Joint> = SeatedReading.joints(side)
    }
}

/** What a Timed Up and Go measured. */
@Serializable
public data class TimedUpAndGoResult(
    /** From "go" to seated again, in seconds. */
    val seconds: Double,
    /** From "go" to standing. null when standing wasn't seen. */
    val riseSeconds: Double?,
    /** From the last moment seen standing to seated. null when the test didn't end seated in view. */
    val sitSeconds: Double?,
    /** Stopped with the button rather than by sitting down in view. */
    val endedByHand: Boolean,
    /** Ran out of time without sitting down. */
    val reachedTimeLimit: Boolean,
    /** Share of the test's frames where the hip and knee were seen, 0..1. The walk is often out of view. */
    val trackedShare: Double,
) {
    /** CDC STEADI: 12 seconds or more means a higher risk of falling. */
    public val atFallRisk: Boolean get() = TimedUpAndGoNorms.isAtFallRisk(seconds)
}

/** Reference for the Timed Up and Go, from CDC STEADI ("Assessment: Timed Up & Go"). */
public object TimedUpAndGoNorms {
    /** Seconds at or above which an older adult is at risk of falling. */
    public const val FALL_RISK_CUTOFF: Double = 12.0

    public fun isAtFallRisk(seconds: Double): Boolean = seconds >= FALL_RISK_CUTOFF
}

/** What the patient walks with, noted with each result (STEADI asks for it). */
@Serializable
public enum class WalkingAid(public val rawValue: String) { NONE("none"), CANE("cane"), WALKER("walker") }
