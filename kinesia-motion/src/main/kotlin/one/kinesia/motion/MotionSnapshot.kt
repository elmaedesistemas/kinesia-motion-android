package one.kinesia.motion

/** Progress of a first measurement ("baseline"). */
public data class BaselineProgress(
    val repsDone: Int,
    val repsNeeded: Int,
    /** Set when the measurement is finished. */
    val result: Double? = null,
) {
    val isFinished: Boolean get() = result != null
}

/** Everything a screen needs to draw the session, in one value. */
public data class MotionSnapshot(
    /** Current smoothed value of the exercise's primary measure. */
    val value: Double? = null,
    val best: Double = 0.0,
    val repCount: Int = 0,
    val rejectedCount: Int = 0,
    val lastRep: Rep? = null,
    /** Hold exercises: 0..1 while holding, null otherwise. */
    val holdProgress: Double? = null,
    /** Weakest detector confidence among the measured joints, 0..1. null = unknown. */
    val confidence: Double? = null,
    /** Placement problems to fix before measuring. Empty = fine. */
    val setupIssues: Set<SetupIssue> = emptySet(),
    val isVisible: Boolean = false,
    val missingJoints: List<Joint> = emptyList(),
    val isRunning: Boolean = false,
    val baseline: BaselineProgress? = null,
)
