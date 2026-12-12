//
//  MovementScreen.kt
//  KinesiaMotion (Android)
//
//  Created by Deiby Mejia Ruiz on 11/12/26.
//
//  Scored movement tests: squat, single-leg squat and lunge. Each test counts a few reps and scores
//  them 0–100 from depth, knee alignment, pelvis and trunk control. No camera, no UI. The thresholds
//  are provisional until a physio validates them. Same rules and numbers as MovementScreen.swift.
//

package one.kinesia.motion

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The tests of a movement screen. Serial names are stored in `outcome_scores.answers`: never renamed. */
@Serializable
public enum class MovementTestKind {
    /** Both legs, facing the camera. */
    @SerialName("squat") SQUAT,
    /** One leg, facing the camera. Done on each leg. */
    @SerialName("singleLegSquat") SINGLE_LEG_SQUAT,
    /** One leg forward, side to the camera. Done with each leg forward. */
    @SerialName("lunge") LUNGE;

    /** As stored, same as iOS's raw value. */
    public val rawValue: String get() = when (this) {
        SQUAT -> "squat"
        SINGLE_LEG_SQUAT -> "singleLegSquat"
        LUNGE -> "lunge"
    }

    /** How the patient stands to the camera. */
    public val view: ScreenView get() = if (this == LUNGE) ScreenView.SIDE else ScreenView.FRONT
    /** Done once per leg ([MovementTest.side] is the working leg). */
    public val isPerSide: Boolean get() = this != SQUAT
}

/** How the patient stands to the camera. */
@Serializable
public enum class ScreenView { @SerialName("front") FRONT, @SerialName("side") SIDE }

/** One rep's worst moment. Angles in degrees. */
@Serializable
public data class ScreenRep(
    /** Squats: how far the hips went down, as a share of the leg's length. Lunge: front knee flexion, degrees. */
    val depth: Double,
    /** Knee toward the midline (frontal plane projection angle), the worse knee; + = inward. null in the lunge. */
    val kneeValgus: Double?,
    /** Hip line tilt from the standing posture. null in the lunge. */
    val pelvicDrop: Double?,
    /** Trunk away from its standing posture: sideways from the front, forward from the side. */
    val trunkLean: Double,
    val duration: Double,
)

/** A test's score, 0–100 each. [pelvis] and [alignment] are null where the view can't see them. */
@Serializable
public data class ScreenScore(
    val depth: Int,
    val alignment: Int?,
    val pelvis: Int?,
    val trunk: Int,
    /** Weighted mean: depth 30%, alignment 30%, pelvis 20%, trunk 20% (re-weighted over the parts there are). */
    val total: Int,
)

/** One finished test. */
@Serializable
public data class MovementTestResult(
    val kind: MovementTestKind,
    /** The working leg for single-leg tests; null for the squat. */
    val side: BodySide?,
    val reps: List<ScreenRep>,
    val score: ScreenScore,
)

/** How to score. Every value is provisional until validated with a physio. */
public object MovementScoring {
    /** (full marks, zero) for the depth. */
    public fun depthRange(kind: MovementTestKind): Pair<Double, Double> = when (kind) {
        MovementTestKind.SQUAT -> 0.40 to 0.10
        MovementTestKind.SINGLE_LEG_SQUAT -> 0.25 to 0.05
        MovementTestKind.LUNGE -> 90.0 to 30.0
    }
    public val valgusRange: Pair<Double, Double> = 5.0 to 20.0
    public val pelvicDropRange: Pair<Double, Double> = 3.0 to 12.0
    public fun trunkRange(kind: MovementTestKind): Pair<Double, Double> =
        if (kind.view == ScreenView.SIDE) 15.0 to 40.0 else 5.0 to 20.0

    /** 100 at or past [full], 0 at or past [zero], linear between. */
    public fun points(value: Double, full: Double, zero: Double): Double {
        if (full == zero) return if (value >= full) 100.0 else 0.0
        return ((value - zero) / (full - zero)).coerceIn(0.0, 1.0) * 100
    }

    public fun score(kind: MovementTestKind, reps: List<ScreenRep>): ScreenScore {
        if (reps.isEmpty()) return ScreenScore(0, null, null, 0, 0)
        fun mean(values: List<Double>): Double? = if (values.isEmpty()) null else values.average()

        val (dFull, dZero) = depthRange(kind)
        val depth = mean(reps.map { points(it.depth, dFull, dZero) }) ?: 0.0
        val alignment = mean(reps.mapNotNull { it.kneeValgus }.map { points(maxOf(it, 0.0), valgusRange.first, valgusRange.second) })
        val pelvis = mean(reps.mapNotNull { it.pelvicDrop }.map { points(abs(it), pelvicDropRange.first, pelvicDropRange.second) })
        val (tFull, tZero) = trunkRange(kind)
        val trunk = mean(reps.map { points(abs(it.trunkLean), tFull, tZero) }) ?: 0.0

        var weighted = depth * 0.3 + trunk * 0.2
        var weights = 0.5
        if (alignment != null) { weighted += alignment * 0.3; weights += 0.3 }
        if (pelvis != null) { weighted += pelvis * 0.2; weights += 0.2 }
        return ScreenScore(
            depth = round(depth),
            alignment = alignment?.let(::round),
            pelvis = pelvis?.let(::round),
            trunk = round(trunk),
            total = round(weighted / weights),
        )
    }

    /** The screen's score: the mean of the tests, each single-leg test as the mean of its two sides. */
    public fun overall(results: List<MovementTestResult>): Int? {
        val byKind = results.groupBy { it.kind }
        val tests = MovementTestKind.entries.mapNotNull { kind ->
            byKind[kind]?.takeIf { it.isNotEmpty() }?.let { done -> done.sumOf { it.score.total }.toDouble() / done.size }
        }
        if (tests.isEmpty()) return null
        return round(tests.average())
    }

    /** Points between the left and the right leg in a single-leg test (0 = alike), null without both. */
    public fun sideGap(results: List<MovementTestResult>, kind: MovementTestKind): Int? {
        val left = results.firstOrNull { it.kind == kind && it.side == BodySide.LEFT } ?: return null
        val right = results.firstOrNull { it.kind == kind && it.side == BodySide.RIGHT } ?: return null
        return abs(left.score.total - right.score.total)
    }

    /** Rounds half away from zero, like Swift's `rounded()`. */
    private fun round(value: Double): Int = if (value >= 0) (value + 0.5).toInt() else -((-value + 0.5).toInt())
}

/** What a [MovementTest] reports. */
public sealed interface MovementTestEvent {
    /** Standing posture learned: the patient can start. */
    public data object Ready : MovementTestEvent
    public data class RepCompleted(val rep: ScreenRep, val count: Int) : MovementTestEvent
    public data class Finished(val result: MovementTestResult) : MovementTestEvent
}

/**
 * Runs one test: learns the standing posture, counts [targetReps] reps and scores them.
 *
 * Flow: feed every pose to [process]. After [restFrames] frames standing with the needed joints in view,
 * [MovementTestEvent.Ready] fires and reps start counting. A rep starts when the hips (or the front knee,
 * in the lunge) go past [startDepth] and ends when they come back under [endDepth]; it counts when it
 * went past [minimumDepth]. After [targetReps] reps the test is finished.
 */
public class MovementTest(
    public val kind: MovementTestKind,
    side: BodySide? = null,
    public val targetReps: Int = 5,
    /** Frames standing with the joints in view that make up the standing posture. */
    public val restFrames: Int = 15,
    /** EMA factor for the depth signal. 1 = no smoothing. */
    public val smoothing: Double = 0.5,
    /** Fastest a rep can be, seconds. */
    public val minimumDuration: Double = 0.4,
) {
    /** The working leg: the stance leg in the single-leg squat, the front leg in the lunge. */
    public val side: BodySide? = if (kind.isPerSide) side ?: BodySide.LEFT else null

    public var isReady: Boolean = false
        private set
    private val _reps = mutableListOf<ScreenRep>()
    public val reps: List<ScreenRep> get() = _reps
    public var isFinished: Boolean = false
        private set
    /** The live depth signal (same units as [ScreenRep.depth]), null before the standing posture. */
    public var depth: Double? = null
        private set

    private data class Frame(val hipY: Double, val legLength: Double, val hipTilt: Double, val trunk: Double)

    private val restSamples = mutableListOf<Frame>()
    private var rest: Frame? = null
    private var inRep = false
    private var repStart = 0.0
    private var peakDepth = 0.0
    private var worstValgus: Double? = null
    private var worstDrop: Double? = null
    private var worstLean = 0.0

    public val startDepth: Double get() = if (kind == MovementTestKind.LUNGE) 25.0 else 0.06
    public val endDepth: Double get() = if (kind == MovementTestKind.LUNGE) 15.0 else 0.04
    public val minimumDepth: Double get() = if (kind == MovementTestKind.LUNGE) 30.0 else 0.08

    /** Joints the test needs in view. */
    public val joints: List<Joint>
        get() {
            val side = side
            if (kind.view == ScreenView.SIDE && side != null) {
                return listOf(Joint.shoulder(side), Joint.hip(side), Joint.knee(side), Joint.ankle(side))
            }
            return listOf(
                Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER, Joint.LEFT_HIP, Joint.RIGHT_HIP,
                Joint.LEFT_KNEE, Joint.RIGHT_KNEE, Joint.LEFT_ANKLE, Joint.RIGHT_ANKLE,
            )
        }

    public fun process(pose: Pose): List<MovementTestEvent> {
        if (isFinished) return emptyList()
        val frame = read(pose) ?: return emptyList()

        val rest = rest ?: run {
            restSamples += frame
            if (restSamples.size < restFrames) return emptyList()
            this.rest = Frame(
                restSamples.map { it.hipY }.average(),
                restSamples.map { it.legLength }.average(),
                restSamples.map { it.hipTilt }.average(),
                restSamples.map { it.trunk }.average(),
            )
            isReady = true
            return listOf(MovementTestEvent.Ready)
        }

        val raw = if (kind == MovementTestKind.LUNGE) {
            val side = side ?: return emptyList()
            kneeFlexion(pose, side) ?: return emptyList()
        } else {
            if (rest.legLength <= 0) return emptyList()
            (frame.hipY - rest.hipY) / rest.legLength
        }
        val signal = depth?.let { it + smoothing * (raw - it) } ?: raw
        depth = signal

        if (!inRep && signal > startDepth) {
            inRep = true
            repStart = pose.timestamp
            peakDepth = signal
            worstValgus = null
            worstDrop = null
            worstLean = 0.0
        }
        if (!inRep) return emptyList()

        peakDepth = maxOf(peakDepth, signal)
        val lean = frame.trunk - rest.trunk
        if (abs(lean) > abs(worstLean)) worstLean = lean
        if (kind.view == ScreenView.FRONT) {
            val drop = frame.hipTilt - rest.hipTilt
            if (worstDrop == null || abs(drop) > abs(worstDrop ?: 0.0)) worstDrop = drop
            valgus(pose, side?.let { listOf(it) } ?: listOf(BodySide.LEFT, BodySide.RIGHT))?.let { valgus ->
                worstValgus = maxOf(worstValgus ?: valgus, valgus)
            }
        }

        if (signal >= endDepth) return emptyList()
        inRep = false
        val duration = pose.timestamp - repStart
        if (peakDepth < minimumDepth || duration < minimumDuration) return emptyList()

        val front = kind.view == ScreenView.FRONT
        val rep = ScreenRep(
            depth = peakDepth,
            kneeValgus = if (front) worstValgus ?: 0.0 else null,
            pelvicDrop = if (front) worstDrop ?: 0.0 else null,
            trunkLean = worstLean,
            duration = duration,
        )
        _reps += rep
        val events = mutableListOf<MovementTestEvent>(MovementTestEvent.RepCompleted(rep, _reps.size))
        if (_reps.size >= targetReps) {
            isFinished = true
            events += MovementTestEvent.Finished(result)
        }
        return events
    }

    /** The result so far (also to stop early). */
    public val result: MovementTestResult
        get() = MovementTestResult(kind, side, reps.toList(), MovementScoring.score(kind, reps))

    // Reading a frame

    private fun read(pose: Pose): Frame? {
        val side = side
        if (kind.view == ScreenView.SIDE && side != null) {
            val shoulder = pose[Joint.shoulder(side)] ?: return null
            val hip = pose[Joint.hip(side)] ?: return null
            val knee = pose[Joint.knee(side)] ?: return null
            val ankle = pose[Joint.ankle(side)] ?: return null
            return Frame(hip.y, distance(hip, knee) + distance(knee, ankle), 0.0, lean(hip, shoulder))
        }
        val ls = pose[Joint.LEFT_SHOULDER] ?: return null
        val rs = pose[Joint.RIGHT_SHOULDER] ?: return null
        val lh = pose[Joint.LEFT_HIP] ?: return null
        val rh = pose[Joint.RIGHT_HIP] ?: return null
        val lk = pose[Joint.LEFT_KNEE] ?: return null
        val rk = pose[Joint.RIGHT_KNEE] ?: return null
        val la = pose[Joint.LEFT_ANKLE] ?: return null
        val ra = pose[Joint.RIGHT_ANKLE] ?: return null
        val midHip = Point((lh.x + rh.x) / 2, (lh.y + rh.y) / 2)
        val midShoulder = Point((ls.x + rs.x) / 2, (ls.y + rs.y) / 2)
        val legs = (distance(lh, lk) + distance(lk, la) + distance(rh, rk) + distance(rk, ra)) / 2
        // The single-leg squat follows the stance hip: the other one is free to drop.
        val hipY = when (side) {
            BodySide.LEFT -> lh.y
            BodySide.RIGHT -> rh.y
            null -> midHip.y
        }
        return Frame(hipY, legs, signedTilt(lh, rh), lean(midHip, midShoulder))
    }

    internal companion object {
        fun distance(a: Point, b: Point): Double = hypot(a.x - b.x, a.y - b.y)

        /** Degrees the line from [from] up to [to] leans from vertical, signed by the direction in the image. */
        fun lean(from: Point, to: Point): Double {
            val dx = to.x - from.x
            val dy = from.y - to.y
            if (dx == 0.0 && dy == 0.0) return 0.0
            return atan2(dx, dy) * 180 / PI
        }

        /** Hip line tilt in degrees, signed: + = the right hip lower in the image. */
        fun signedTilt(left: Point, right: Point): Double {
            val dx = abs(right.x - left.x)
            val dy = right.y - left.y
            if (dx == 0.0 && dy == 0.0) return 0.0
            return atan2(dy, dx) * 180 / PI
        }

        fun kneeFlexion(pose: Pose, side: BodySide): Double? {
            val hip = pose[Joint.hip(side)] ?: return null
            val knee = pose[Joint.knee(side)] ?: return null
            val ankle = pose[Joint.ankle(side)] ?: return null
            val angle = Geometry.angle(knee, hip, ankle) ?: return null
            return 180 - angle
        }

        /**
         * Frontal plane projection angle of the worse knee: 180° minus the hip–knee–ankle angle, + when the
         * knee sits toward the midline of the hip–ankle line (valgus), − when outward.
         */
        fun valgus(pose: Pose, legs: List<BodySide>): Double? = legs.mapNotNull { side ->
            val hip = pose[Joint.hip(side)] ?: return@mapNotNull null
            val knee = pose[Joint.knee(side)] ?: return@mapNotNull null
            val ankle = pose[Joint.ankle(side)] ?: return@mapNotNull null
            val otherHip = pose[Joint.hip(side.opposite)] ?: return@mapNotNull null
            val angle = Geometry.angle(knee, hip, ankle) ?: return@mapNotNull null
            val span = ankle.y - hip.y
            if (span == 0.0) return@mapNotNull null
            val t = (knee.y - hip.y) / span
            val lineX = hip.x + t * (ankle.x - hip.x)
            val offset = knee.x - lineX
            val medial = otherHip.x - hip.x
            val sign = if (offset * medial > 0) 1.0 else -1.0
            (180 - angle) * sign
        }.maxOrNull()
    }
}
