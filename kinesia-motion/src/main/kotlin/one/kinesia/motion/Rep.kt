package one.kinesia.motion

import kotlin.math.max
import kotlin.math.sqrt

/** One finished repetition (or hold). */
public data class Rep(
    /** Highest value of the rep. For a hold: the median of the held window. */
    val peak: Double,
    /** Whole rep, rest to rest, in seconds. For a hold: the time it was held. */
    val duration: Double,
    /** Rules broken for a meaningful part of the rep. Empty = clean rep. */
    val faults: Set<FormFeedback> = emptySet(),
    /** From leaving rest to the peak (to the start of the hold, for holds). */
    val riseDuration: Double = 0.0,
    /** Fastest movement during the rep, in degrees per second. */
    val peakVelocity: Double = 0.0,
    /** Average detector confidence of the measured joints, 0..1. null when the source gives none. */
    val confidence: Double? = null,
    /**
     * The joints were out of sight for too much of the rep (too few frames, a long gap, or mostly
     * unclear frames), so its form couldn't be checked. Such a rep is rejected.
     */
    val lostTracking: Boolean = false,
    /**
     * The patient stood the wrong way for most of the rep: facing the camera in a side-view
     * exercise ([SetupIssue.TURN_SIDEWAYS]) or sideways in a front-view one ([SetupIssue.FACE_CAMERA]).
     * The angle can't be read that way, so such a rep is rejected. null = stood right.
     */
    val viewIssue: SetupIssue? = null,
) {
    val isClean: Boolean get() = faults.isEmpty() && !lostTracking && viewIssue == null

    /** From the peak back to rest. 0 for holds. */
    val returnDuration: Double get() = max(0.0, duration - riseDuration)
}

/** How much the peaks vary (standard deviation, degrees). Low = consistent reps. */
public val List<Rep>.peakSpread: Double?
    get() {
        if (size <= 1) return null
        val peaks = map { it.peak }
        val mean = peaks.sum() / size
        return sqrt(peaks.sumOf { (it - mean) * (it - mean) } / (size - 1))
    }

/** Whether the joints an exercise needs are in view. */
public data class Visibility(
    val isVisible: Boolean,
    /** Empty when visible. Otherwise, what to ask the user to show. */
    val missingJoints: List<Joint>,
)

/** What happened on this frame. The app reacts (voice, haptics, UI). */
public sealed interface MotionEvent {
    public data class RepCompleted(val rep: Rep) : MotionEvent
    public data class RepRejected(val rep: Rep) : MotionEvent

    /** Hold exercises: the value settled above the threshold and the clock started. */
    public data object HoldStarted : MotionEvent

    /** Live cue while moving: fired once per rep per fault. */
    public data class FormFault(val feedback: FormFeedback) : MotionEvent

    /** The required joints came into view or left it (debounced). */
    public data class VisibilityChanged(val visibility: Visibility) : MotionEvent

    /** The first measurement finished: median of the clean reps' peaks. */
    public data class BaselineCompleted(val value: Double) : MotionEvent

    /** The placement problems changed (debounced). Empty = the setup is fine now. */
    public data class SetupChanged(val issues: Set<SetupIssue>) : MotionEvent
}

/** Middle value; average of the two middle values when the count is even. */
internal fun List<Double>.median(): Double? {
    if (isEmpty()) return null
    val sorted = sorted()
    val middle = sorted.size / 2
    return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2 else sorted[middle]
}
