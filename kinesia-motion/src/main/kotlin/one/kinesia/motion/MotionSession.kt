package one.kinesia.motion

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The SDK's front door: connect a pose source, read [snapshot], listen to [events].
 *
 * ```kotlin
 * val session = MotionSession(ExerciseLibrary.elbowFlexion, BodySide.RIGHT)
 * session.start(camera, lifecycleScope)
 * lifecycleScope.launch { session.events.collect { … } }
 * ```
 *
 * Safe to call from any thread; collecting on the main thread is the usual setup.
 */
public class MotionSession(
    exercise: ExerciseDefinition,
    side: BodySide,
    private val smoothing: Double = 0.5,
    space: MeasureSpace? = null,
) {
    public var exercise: ExerciseDefinition = exercise
        private set
    public var side: BodySide = side
        private set

    /**
     * Where angles are measured:
     * - [MeasureSpace.IMAGE]: 2D, on the camera image. Works with any pose source.
     * - [MeasureSpace.WORLD]: 3D. Needs a source that gives world points (`CameraPoseProvider(world = true)`).
     * - null (default): 3D whenever the pose has it, 2D otherwise.
     * Changing it applies from the next frame; the reps so far stay.
     */
    public var space: MeasureSpace? = space
        set(value) {
            field = value
            synchronized(lock) { engine.space = value }
        }

    /** Frames in a row before visibility flips (~0.25 s at 24 FPS). */
    public var framesToConfirmVisibility: Int = 6
    /** Thresholds for the placement check. */
    public var setupCheck: SetupCheck = SetupCheck()
    /** Frames in a row before the placement issues change (~0.5 s at 24 FPS). */
    public var framesToConfirmSetup: Int = 12

    private val lock = Any()
    private var engine = makeEngine()
    private val recorder = MotionRecorder()
    private var best: RepMotion? = null
    private var snap = MotionSnapshot(missingJoints = exercise.primary.joints(side))
    private val state = MutableStateFlow(snap)
    private val _events = MutableSharedFlow<MotionEvent>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private var visibilityStreak = 0
    private var pendingSetup: Set<SetupIssue> = emptySet()
    private var setupStreak = 0
    private var job: Job? = null

    /** Everything a screen needs, updated after every frame. */
    public val snapshot: StateFlow<MotionSnapshot> = state.asStateFlow()

    /** Every event, in order, to every collector. Only events after collection starts are seen. */
    public val events: SharedFlow<MotionEvent> = _events.asSharedFlow()

    /** Peaks of the clean reps so far. Read it when saving a session. */
    public val peaks: List<Double> get() = synchronized(lock) { engine.peaks }
    /** The clean reps so far, with their timing and confidence. */
    public val reps: List<Rep> get() = synchronized(lock) { engine.reps }

    /**
     * The clean rep with the highest peak, as body points over time, to save and play back.
     * null until a clean rep ends, or when [recordsMotion] is off.
     */
    public val bestMotion: RepMotion? get() = synchronized(lock) { best }

    /** Keeps the last seconds of poses to cut out [bestMotion]. Off: nothing is kept. */
    public var recordsMotion: Boolean = true
        set(value) {
            field = value
            if (!value) synchronized(lock) { recorder.clear(); best = null }
        }

    // Running

    /** Starts reading poses in [scope]. Calling it again replaces the previous source. */
    public fun start(provider: PoseProvider, scope: CoroutineScope) {
        stop()
        job = scope.launch { run(provider) }
    }

    /** Stops reading. The provider's flow is cancelled, so a camera turns itself off. */
    public fun stop() {
        job?.cancel()
        job = null
        publish { copy(isRunning = false) }
    }

    /**
     * Reads poses until the source ends or the coroutine is cancelled.
     * Use it when you manage the coroutine yourself (and in tests).
     */
    public suspend fun run(provider: PoseProvider) {
        publish { copy(isRunning = true) }
        try {
            provider.poses().collect { process(it) }
        } finally {
            publish { copy(isRunning = false) }
        }
    }

    /** Feeds one pose by hand. Returns what happened on this frame. */
    public fun process(pose: Pose): List<MotionEvent> {
        val events = synchronized(lock) {
            val events = mutableListOf<MotionEvent>()
            events += updateVisibility(pose)
            events += updateSetup(pose)
            // Standing the wrong way spoils the angle: the engine rejects reps done like that.
            engine.viewIssue = snap.setupIssues.firstOrNull { it == SetupIssue.TURN_SIDEWAYS || it == SetupIssue.FACE_CAMERA }
            events += engine.process(pose)

            snap = snap.copy(
                value = engine.value,
                best = engine.best,
                repCount = engine.count,
                rejectedCount = engine.rejected.size,
                holdProgress = engine.holdProgress,
                confidence = engine.confidence,
            )
            if (recordsMotion) recorder.add(pose, engine.value)
            events += updateBaseline()

            for (event in events) {
                when (event) {
                    is MotionEvent.RepCompleted -> {
                        snap = snap.copy(lastRep = event.rep)
                        val motion = if (recordsMotion) recorder.cut(event.rep) else null
                        if (motion != null && motion.peak >= (best?.peak ?: Double.NEGATIVE_INFINITY)) best = motion
                    }
                    is MotionEvent.RepRejected -> snap = snap.copy(lastRep = event.rep)
                    else -> {}
                }
            }
            state.value = snap
            events
        }
        events.forEach { _events.tryEmit(it) }
        return events
    }

    // Configuration

    /** Switches exercise or side and starts counting from zero. */
    public fun configure(exercise: ExerciseDefinition, side: BodySide): Unit = synchronized(lock) {
        this.exercise = exercise
        this.side = side
        resetLocked()
    }

    /** Clears reps and values, keeps the source running. */
    public fun reset(): Unit = synchronized(lock) { resetLocked() }

    private fun resetLocked() {
        engine = makeEngine()
        recorder.clear()
        best = null
        visibilityStreak = 0
        pendingSetup = emptySet()
        setupStreak = 0
        snap = MotionSnapshot(isRunning = snap.isRunning, missingJoints = requiredJoints)
        state.value = snap
    }

    // First measurement

    /**
     * Starts a first measurement: counts from zero and finishes after [reps] clean reps
     * (clean holds, for hold exercises).
     * Rejected reps don't count, so the starting point is measured with good form.
     */
    public fun startBaseline(reps: Int = 3): Unit = synchronized(lock) {
        resetLocked()
        snap = snap.copy(baseline = BaselineProgress(repsDone = 0, repsNeeded = reps))
        state.value = snap
    }

    /** Finishes early with the clean reps done so far (at least one). */
    public fun finishBaseline() {
        val value = synchronized(lock) {
            val baseline = snap.baseline ?: return
            if (baseline.isFinished) return
            val value = engine.peaks.median() ?: return
            snap = snap.copy(baseline = baseline.copy(result = value))
            state.value = snap
            value
        }
        _events.tryEmit(MotionEvent.BaselineCompleted(value))
    }

    /** Leaves the first measurement without a result. */
    public fun cancelBaseline() {
        reset()
    }

    private fun updateBaseline(): List<MotionEvent> {
        var baseline = snap.baseline ?: return emptyList()
        if (baseline.isFinished) return emptyList()

        baseline = baseline.copy(repsDone = minOf(engine.count, baseline.repsNeeded))
        val events = mutableListOf<MotionEvent>()

        val value = engine.peaks.take(baseline.repsNeeded).median()
        if (engine.count >= baseline.repsNeeded && value != null) {
            baseline = baseline.copy(result = value)
            events += MotionEvent.BaselineCompleted(value)
        }

        snap = snap.copy(baseline = baseline)
        return events
    }

    // Visibility

    private val requiredJoints: List<Joint> get() = exercise.primary.joints(side)

    private fun updateVisibility(pose: Pose): List<MotionEvent> {
        val missing = requiredJoints.filter { pose[it] == null }
        val seesAll = missing.isEmpty()

        if (seesAll == snap.isVisible) {
            visibilityStreak = 0
            if (!seesAll) snap = snap.copy(missingJoints = missing)
            return emptyList()
        }

        visibilityStreak += 1
        if (visibilityStreak < framesToConfirmVisibility) return emptyList()

        visibilityStreak = 0
        snap = snap.copy(isVisible = seesAll, missingJoints = missing)
        return listOf(MotionEvent.VisibilityChanged(Visibility(seesAll, missing)))
    }

    // Placement

    private fun updateSetup(pose: Pose): List<MotionEvent> {
        val issues = setupCheck.issues(pose, exercise, side)

        if (issues == snap.setupIssues) {
            setupStreak = 0
            return emptyList()
        }

        if (issues == pendingSetup) {
            setupStreak += 1
        } else {
            pendingSetup = issues
            setupStreak = 1
        }
        if (setupStreak < framesToConfirmSetup) return emptyList()

        setupStreak = 0
        snap = snap.copy(setupIssues = issues)
        return listOf(MotionEvent.SetupChanged(issues))
    }

    // Helpers

    private fun publish(change: MotionSnapshot.() -> MotionSnapshot): Unit = synchronized(lock) {
        snap = snap.change()
        state.value = snap
    }

    private fun makeEngine(): RepEngine =
        RepEngine(exercise, side).also {
            it.smoothing = smoothing
            it.space = space
        }
}
