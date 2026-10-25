package one.kinesia.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Builds a right-arm pose with an exact elbow flexion.
 * [upperArm] = how far the upper arm swings away from hanging straight down.
 */
fun elbowPose(flexion: Double, upperArm: Double = 0.0, time: Double = 0.0): Pose {
    val r = PI / 180
    val shoulder = Point(0.0, 0.0)
    val elbow = Point(100 * sin(upperArm * r), 100 * cos(upperArm * r))
    val wrist = Point(
        elbow.x + 100 * sin((upperArm + flexion) * r),
        elbow.y + 100 * cos((upperArm + flexion) * r),
    )
    return Pose(
        mapOf(Joint.RIGHT_SHOULDER to shoulder, Joint.RIGHT_ELBOW to elbow, Joint.RIGHT_WRIST to wrist),
        time,
    )
}

fun isClose(value: Double?, expected: Double): Boolean =
    value != null && abs(value - expected) < 0.001

/** 0 → peak → 0 in 10° steps, at ~24 FPS. The exact peak is always included. */
fun oneRep(peak: Double, upperArm: Double = 0.0, startingAt: Double = 0.0): List<Pose> {
    val up = generateSequence(0.0) { it + 10 }.takeWhile { it < peak }.toList() + peak
    val angles = up + up.reversed().drop(1)
    return angles.mapIndexed { index, angle ->
        elbowPose(angle, upperArm, startingAt + index / 24.0)
    }
}

/**
 * A person standing still with arms by their sides, as 2D pixels (y down).
 * Each side's shoulder, hip, knee and ankle are stacked vertically, so the same pose
 * works for side and front views: every measure in the library reads ~0 here.
 */
fun standingPose(time: Double = 0.0): Pose {
    val points = mutableMapOf(
        Joint.NOSE to Point(0.0, -40.0),
        Joint.NECK to Point(0.0, 0.0),
        Joint.ROOT to Point(0.0, 300.0),
    )
    for (side in BodySide.entries) {
        val x = if (side == BodySide.LEFT) 60.0 else -60.0
        points[Joint.ear(side)] = Point(x / 3, -50.0)
        points[Joint.shoulder(side)] = Point(x, 0.0)
        points[Joint.elbow(side)] = Point(x, 150.0)
        points[Joint.wrist(side)] = Point(x, 280.0)
        points[Joint.hip(side)] = Point(x * 0.7, 300.0)
        points[Joint.knee(side)] = Point(x * 0.7, 500.0)
        points[Joint.ankle(side)] = Point(x * 0.7, 700.0)
    }
    return Pose(points, time)
}

fun Pose.with(joint: Joint, point: Point?): Pose =
    copy(points = if (point == null) points - joint else points + (joint to point))
