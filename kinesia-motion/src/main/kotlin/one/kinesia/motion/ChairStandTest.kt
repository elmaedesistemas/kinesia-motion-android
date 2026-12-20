//
//  ChairStandTest.kt
//  KinesiaMotion (Android)
//
//  Created by Deiby Mejia Ruiz on 9/12/26.
//
//  The 30-second chair stand test (CDC STEADI): how many times the patient stands up fully from a
//  chair in 30 seconds, arms crossed. Seen from the side. Reads the thigh's angle from vertical
//  (about 90° seated, near 0° standing) and the knee, so a half stand doesn't count.
//  Same thresholds and rules as ChairStandTest.swift.
//

package one.kinesia.motion

import kotlinx.serialization.Serializable

/**
 * Counts full stands from a chair in a fixed time. No camera, no UI.
 *
 * Flow: feed every pose to [process]. Once the patient has sat still for [settleTime], [isReady]
 * turns true; then [start] (after the app's countdown) starts the clock. The test finishes by
 * itself after [duration]; [stop] ends it early.
 */
public class ChairStandTest(
    /** Length of the test, seconds. */
    public val duration: Double = 30.0,
    /** Thigh from vertical at or above which the patient is seated. */
    public val seatedAngle: Double = 60.0,
    /** Thigh from vertical at or below which the patient is standing. */
    public val standingAngle: Double = 25.0,
    /** Knee flexion at or below which the knee is straight enough to call it standing. */
    public val straightKnee: Double = 30.0,
    /** When time runs out mid-rise, the stand counts if the thigh is past this (more than halfway up). */
    public val halfwayAngle: Double = 45.0,
    /** Seconds seated and still before the test is ready. */
    public val settleTime: Double = 0.5,
    /** EMA factor for the angles. 1 = no smoothing. */
    public val smoothing: Double = 0.5,
) {
    public enum class Posture { SEATED, RISING, STANDING }

    public sealed interface Phase {
        /** Getting into the chair; the clock hasn't started. */
        public data object Waiting : Phase
        /** Counting. [remaining] in seconds. */
        public data class Running(val remaining: Double) : Phase
        public data class Finished(val result: ChairStandResult) : Phase
    }

    public sealed interface Event {
        /** The patient sat down and stayed still: the test can start. */
        public data object Ready : Event
        /** A full stand counted. [count] = stands so far. */
        public data class StandCompleted(val count: Int) : Event
        public data class Finished(val result: ChairStandResult) : Event
    }

    public var phase: Phase = Phase.Waiting
        private set
    public var posture: Posture? = null
        private set
    /** Smoothed thigh angle from vertical. null until the hip and knee are seen. */
    public var thighAngle: Double? = null
        private set
    /** Smoothed knee flexion. null when the ankle isn't seen. */
    public var kneeFlexion: Double? = null
        private set
    public var stands: Int = 0
        private set
    /** The side the angles come from on the last frame (the one the detector sees better). */
    public var side: BodySide? = null
        private set

    private var seatedSince: Double? = null
    private var announcedReady = false
    private var startTime: Double? = null
    private val standTimes = mutableListOf<Double>()
    private var runningFrames = 0
    private var seenFrames = 0

    /** Seated and still: [start] will begin the test. */
    public val isReady: Boolean get() = phase == Phase.Waiting && announcedReady && posture == Posture.SEATED

    public val isRunning: Boolean get() = phase is Phase.Running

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
                if (posture == Posture.SEATED && since != null && pose.timestamp - since >= settleTime && !announcedReady) {
                    announcedReady = true
                    events += Event.Ready
                } else if (posture != Posture.SEATED && announcedReady) {
                    announcedReady = false
                }
            }
            is Phase.Running -> {
                val start = startTime
                if (start != null) {
                    val elapsed = pose.timestamp - start
                    if (elapsed >= duration) {
                        events += Event.Finished(finish(start + duration))
                    } else {
                        phase = Phase.Running(duration - elapsed)
                    }
                }
            }
            is Phase.Finished -> Unit
        }
        return events
    }

    /** Starts the clock. Does nothing unless the patient is ready (seated and still). */
    public fun start(time: Double): Boolean {
        if (!isReady) return false
        startTime = time
        stands = 0
        standTimes.clear()
        runningFrames = 0
        seenFrames = 0
        phase = Phase.Running(duration)
        return true
    }

    /** Ends the test now (the patient stopped, or the app closes). Returns the result so far. */
    public fun stop(time: Double): ChairStandResult? {
        val start = startTime
        if (!isRunning || start == null) return null
        return finish(minOf(time, start + duration))
    }

    /** Back to waiting, for another try. */
    public fun reset() {
        phase = Phase.Waiting
        posture = null
        thighAngle = null
        kneeFlexion = null
        stands = 0
        side = null
        seatedSince = null
        announcedReady = false
        startTime = null
        standTimes.clear()
        runningFrames = 0
        seenFrames = 0
    }

    private fun updatePosture(time: Double): List<Event> {
        val thigh = thighAngle ?: return emptyList()
        val kneeStraight = kneeFlexion?.let { it <= straightKnee } ?: true
        val previous = posture

        posture = when {
            thigh >= seatedAngle -> Posture.SEATED
            thigh <= standingAngle && kneeStraight -> Posture.STANDING
            posture == Posture.SEATED || posture == null -> Posture.RISING
            // Between the thresholds, standing stays standing until the patient sits again.
            else -> posture
        }

        if (posture == Posture.SEATED) {
            if (previous != Posture.SEATED) seatedSince = time
        } else {
            seatedSince = null
        }

        val start = startTime
        if (!isRunning || posture != Posture.STANDING || previous == Posture.STANDING || start == null) return emptyList()
        stands++
        standTimes += time - start
        return listOf(Event.StandCompleted(stands))
    }

    private fun finish(end: Double): ChairStandResult {
        // CDC: more than halfway up when time runs out counts as a stand.
        val halfStand = posture == Posture.RISING && (thighAngle ?: 90.0) <= halfwayAngle
        val result = ChairStandResult(
            stands = stands + if (halfStand) 1 else 0,
            standTimes = standTimes.toList(),
            countedHalfStand = halfStand,
            duration = end - (startTime ?: end),
            trackedShare = if (runningFrames > 0) seenFrames.toDouble() / runningFrames else 0.0,
        )
        stands = result.stands
        phase = Phase.Finished(result)
        return result
    }

    public companion object {
        /** Joints the test reads, for one side. */
        public fun joints(side: BodySide): List<Joint> = SeatedReading.joints(side)
    }
}

/** The thigh (and knee) of the side the detector sees better, in the image. Shared by the chair tests. */
internal data class SeatedReading(val side: BodySide, val thigh: Double, val knee: Double?) {
    internal companion object {
        private val THIGH = Measure.FromVertical("hip", "knee")
        private val KNEE = Measure.Flexion("hip", "knee", "ankle")

        fun joints(side: BodySide): List<Joint> = (THIGH.joints(side) + KNEE.joints(side)).distinct()

        /** In a side view the far leg is hidden behind the near one and comes with lower confidence. */
        fun read(pose: Pose): SeatedReading? =
            BodySide.entries.mapNotNull { side ->
                val thigh = THIGH.value(pose, side, MeasureSpace.IMAGE) ?: return@mapNotNull null
                val reading = SeatedReading(side, thigh, KNEE.value(pose, side, MeasureSpace.IMAGE))
                val confidence = pose.confidence(listOf(Joint.hip(side), Joint.knee(side))) ?: 0.0
                // A side with its ankle in view is the better one when confidence ties.
                reading to confidence + if (reading.knee == null) 0.0 else 0.001
            }.maxByOrNull { it.second }?.first
    }
}

/** What a chair stand test measured. */
@Serializable
public data class ChairStandResult(
    /** Full stands, plus the last one when it was more than halfway up at the end (CDC rule). */
    val stands: Int,
    /** When each full stand happened, in seconds since the start. */
    val standTimes: List<Double>,
    /** The last stand was counted because it was more than halfway up when time ran out. */
    val countedHalfStand: Boolean,
    /** How long the test ran (shorter than 30 s if it was stopped). */
    val duration: Double,
    /** Share of the test's frames where the hip and knee were seen, 0..1. Low = less reliable. */
    val trackedShare: Double,
) {
    /** The test ran its full time. */
    public val isComplete: Boolean get() = duration >= 29.5
}

/** Sex as the references use it. The test asks; "prefer not to say" means no reference. */
@Serializable
public enum class ReferenceSex { FEMALE, MALE }

/**
 * Reference scores for the 30-second chair stand test, from CDC STEADI ("Assessment: 30-Second
 * Chair Stand", based on Rikli & Jones). Only ages 60–94 have references.
 */
public object ChairStandNorms {
    /** The score below which a result is "below average" for the age and sex. null outside 60–94. */
    public fun belowAverageCutoff(age: Int, sex: ReferenceSex): Int? {
        val (female, male) = when (age) {
            in 60..64 -> 12 to 14
            in 65..69 -> 11 to 12
            in 70..74 -> 10 to 12
            in 75..79 -> 10 to 11
            in 80..84 -> 9 to 10
            in 85..89 -> 8 to 8
            in 90..94 -> 4 to 7
            else -> return null
        }
        return if (sex == ReferenceSex.FEMALE) female else male
    }

    /** Whether [stands] is below the reference. null when there's no reference for the age. */
    public fun isBelowAverage(stands: Int, age: Int, sex: ReferenceSex): Boolean? =
        belowAverageCutoff(age, sex)?.let { stands < it }
}
