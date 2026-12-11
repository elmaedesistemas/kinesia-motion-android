package one.kinesia.motion

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Turns a stream of poses into reps (or holds), checking form along the way.
 * No camera, no UI, fully testable. Not thread-safe: feed it from one thread.
 */
public class RepEngine(
    public val definition: ExerciseDefinition,
    public val side: BodySide,
) {
    /** Share of a rep's frames that may break a rule before the rep is rejected. */
    public var faultTolerance: Double = 0.2
    /** Consecutive bad frames before a live cue fires (~0.25 s at 24 FPS). */
    public var framesToCue: Int = 6
    /** EMA factor for the primary value. 1 = no smoothing. */
    public var smoothing: Double = 0.5
    /**
     * Where angles are measured: [MeasureSpace.IMAGE] (2D), [MeasureSpace.WORLD] (3D, needs poses
     * with world points) or null to use 3D whenever the pose has it.
     */
    public var space: MeasureSpace? = null
    /** Hold exercises: how far (degrees) the value may drift before the hold clock restarts. */
    public var holdTolerance: Double = 5.0
    /** Fewest frames with the joints in view for a rep to count (a rep is ~1 s, 10+ frames at any rate). */
    public var minimumFramesPerRep: Int = 5
    /** Longest stretch (seconds) without the joints in view inside a rep before it no longer counts. */
    public var maximumGap: Double = 0.5
    /** A frame is seen clearly when its measured joints' weakest confidence reaches this. */
    public var clearConfidence: Double = 0.5
    /** Least share of a rep's frames that must be seen clearly. */
    public var minimumClearShare: Double = 0.3
    /**
     * The placement problem the patient has right now, set before each [process] by whoever checks
     * the placement ([MotionSession] does). Only [SetupIssue.TURN_SIDEWAYS] and [SetupIssue.FACE_CAMERA]
     * matter here: standing the wrong way spoils the angle, so a rep done like that is rejected.
     */
    public var viewIssue: SetupIssue? = null
    /** Share of a rep's frames that may be done standing the wrong way before it's rejected. */
    public var wrongViewTolerance: Double = 0.5

    public var value: Double? = null
        private set
    public var best: Double = 0.0
        private set
    private val _reps = mutableListOf<Rep>()
    public val reps: List<Rep> get() = _reps.toList()
    private val _rejected = mutableListOf<Rep>()
    public val rejected: List<Rep> get() = _rejected.toList()
    /** Hold exercises: 0..1 while holding, null otherwise. Drives a progress ring. */
    public var holdProgress: Double? = null
        private set
    /** Weakest detector confidence among the measured joints on the last frame. null = unknown. */
    public var confidence: Double? = null
        private set

    public val count: Int get() = _reps.size
    public val peaks: List<Double> get() = _reps.map { it.peak }

    private var inRep = false
    private var repStart = 0.0
    private var repPeak = 0.0
    private var frames = 0
    private val faultFrames = mutableMapOf<FormFeedback, Int>()
    private val streaks = mutableMapOf<FormFeedback, Int>()
    private val cued = mutableSetOf<FormFeedback>()
    private var holdStart: Double? = null
    private var holdAnchor = 0.0
    private val holdValues = mutableListOf<Double>()
    private var holdDone = false
    private var peakTime = 0.0
    private var maxVelocity = 0.0
    private var velocity = 0.0
    private var previousValue = 0.0
    private var previousTime: Double? = null
    private var confidenceSum = 0.0
    private var confidenceFrames = 0
    private var lastFrameTime: Double? = null
    private var longestGap = 0.0
    private var clearFrames = 0
    private var wrongViewFrames = 0
    private var lastViewIssue: SetupIssue? = null

    public fun process(pose: Pose): List<MotionEvent> {
        val raw = definition.primary.value(pose, side, preferring = space) ?: return emptyList()

        val smoothed = value?.let { it + smoothing * (raw - it) } ?: raw
        value = smoothed
        best = max(best, smoothed)
        confidence = pose.confidence(definition.primary.joints(side))

        val lastTime = previousTime
        velocity = if (lastTime != null && pose.timestamp > lastTime) {
            abs(smoothed - previousValue) / (pose.timestamp - lastTime)
        } else {
            0.0
        }
        previousValue = smoothed
        previousTime = pose.timestamp

        return when (val kind = definition.kind) {
            is ExerciseDefinition.Kind.Reps -> processRep(smoothed, pose, kind.low, kind.high)
            is ExerciseDefinition.Kind.Hold -> processHold(smoothed, pose, kind.threshold, kind.seconds)
        }
    }

    private fun processRep(smoothed: Double, pose: Pose, low: Double, high: Double): List<MotionEvent> {
        val events = mutableListOf<MotionEvent>()

        // Leaving rest: start watching this rep.
        if (!inRep && smoothed > low) {
            startAttempt(pose.timestamp, smoothed)
        }

        if (!inRep) return events

        frames += 1
        track(smoothed, pose.timestamp)
        events += checkForm(pose)

        // Back to rest: judge the rep.
        if (smoothed < low) {
            inRep = false
            // Small movements that never reached `high` are just ignored.
            if (repPeak < high) return events
            events += judge(
                Rep(
                    peak = repPeak,
                    duration = pose.timestamp - repStart,
                    faults = currentFaults(),
                    riseDuration = peakTime - repStart,
                    peakVelocity = maxVelocity,
                    confidence = averageConfidence(),
                    lostTracking = trackingLost(),
                    viewIssue = wrongView(),
                ),
            )
        }

        return events
    }

    /**
     * Reach past [threshold], stay within [holdTolerance] for [seconds], then come back to rest.
     * Dropping out before the clock runs out is ignored, like a partial rep.
     */
    private fun processHold(smoothed: Double, pose: Pose, threshold: Double, seconds: Double): List<MotionEvent> {
        val events = mutableListOf<MotionEvent>()

        if (smoothed <= threshold) {
            inRep = false
            holdDone = false
            holdStart = null
            holdProgress = null
            return events
        }

        if (!inRep) {
            startAttempt(pose.timestamp, smoothed)
        }
        if (!holdDone) {
            track(smoothed, pose.timestamp)
        }

        // One hold per trip: after it's judged, wait for rest before the next one.
        if (holdDone) return events

        // Still climbing (or slipping back): restart the clock from here.
        if (holdStart == null || abs(smoothed - holdAnchor) > holdTolerance) {
            if (holdStart == null) events += MotionEvent.HoldStarted
            holdStart = pose.timestamp
            holdAnchor = smoothed
            holdValues.clear()
            frames = 0
            faultFrames.clear()
            clearFrames = if ((confidence ?: 1.0) >= clearConfidence) 1 else 0
            wrongViewFrames = 0
        }

        frames += 1
        holdValues += smoothed
        events += checkForm(pose)

        val start = holdStart ?: pose.timestamp
        val held = pose.timestamp - start
        holdProgress = min(1.0, held / seconds)

        val median = holdValues.median()
        if (held >= seconds && median != null) {
            holdDone = true
            holdProgress = null
            events += judge(
                Rep(
                    peak = median,
                    duration = held,
                    faults = currentFaults(),
                    riseDuration = start - repStart,
                    peakVelocity = maxVelocity,
                    confidence = averageConfidence(),
                    lostTracking = trackingLost(),
                    viewIssue = wrongView(),
                ),
            )
        }

        return events
    }

    private fun startAttempt(time: Double, value: Double) {
        inRep = true
        repStart = time
        repPeak = value
        frames = 0
        faultFrames.clear()
        streaks.clear()
        cued.clear()
        holdStart = null
        holdValues.clear()
        holdDone = false
        peakTime = time
        maxVelocity = 0.0
        confidenceSum = 0.0
        confidenceFrames = 0
        lastFrameTime = time
        longestGap = 0.0
        clearFrames = 0
        wrongViewFrames = 0
        lastViewIssue = null
    }

    /** Per-frame bookkeeping for the rep's metrics. */
    private fun track(value: Double, time: Double) {
        lastFrameTime?.let { longestGap = max(longestGap, time - it) }
        lastFrameTime = time
        // A source without confidences (recordings, tests) counts as clear.
        if ((confidence ?: 1.0) >= clearConfidence) clearFrames += 1
        viewIssue?.takeIf { it in VIEW_ISSUES }?.let {
            wrongViewFrames += 1
            lastViewIssue = it
        }
        if (value > repPeak) {
            repPeak = value
            peakTime = time
        }
        maxVelocity = max(maxVelocity, velocity)
        confidence?.let {
            confidenceSum += it
            confidenceFrames += 1
        }
    }

    /** Too few frames, a long gap, or mostly unclear frames with the joints in view during this rep. */
    private fun trackingLost(): Boolean =
        frames < minimumFramesPerRep ||
            longestGap > maximumGap ||
            clearFrames < minimumClearShare * max(frames, 1)

    /** The wrong-way placement seen for more than [wrongViewTolerance] of the rep, if any. */
    private fun wrongView(): SetupIssue? =
        lastViewIssue?.takeIf { wrongViewFrames > wrongViewTolerance * max(frames, 1) }

    private fun averageConfidence(): Double? =
        if (confidenceFrames > 0) confidenceSum / confidenceFrames else null

    /** Rules broken for more than [faultTolerance] of the frames. */
    private fun currentFaults(): Set<FormFeedback> =
        faultFrames.filter { it.value.toDouble() / max(frames, 1) > faultTolerance }.keys.toSet()

    private fun judge(rep: Rep): MotionEvent =
        if (rep.isClean) {
            _reps += rep
            MotionEvent.RepCompleted(rep)
        } else {
            _rejected += rep
            MotionEvent.RepRejected(rep)
        }

    public fun reset() {
        value = null
        best = 0.0
        _reps.clear()
        _rejected.clear()
        inRep = false
        frames = 0
        faultFrames.clear()
        streaks.clear()
        cued.clear()
        holdStart = null
        holdValues.clear()
        holdDone = false
        holdProgress = null
        confidence = null
        previousTime = null
        velocity = 0.0
        wrongViewFrames = 0
        lastViewIssue = null
    }

    private fun checkForm(pose: Pose): List<MotionEvent> {
        val events = mutableListOf<MotionEvent>()
        for (rule in definition.rules) {
            val broken = rule.isBroken(pose, side, space, minConfidence = clearConfidence) ?: continue
            val feedback = rule.feedback

            if (broken) {
                faultFrames[feedback] = (faultFrames[feedback] ?: 0) + 1
                val streak = (streaks[feedback] ?: 0) + 1
                streaks[feedback] = streak
                if (streak == framesToCue && feedback !in cued) {
                    cued += feedback
                    events += MotionEvent.FormFault(feedback)
                }
            } else {
                streaks[feedback] = 0
            }
        }
        return events
    }
}

/** Placement problems that spoil the angle itself (not just the framing). */
private val VIEW_ISSUES = setOf(SetupIssue.TURN_SIDEWAYS, SetupIssue.FACE_CAMERA)
