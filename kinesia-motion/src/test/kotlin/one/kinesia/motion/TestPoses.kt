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

/**
 * The right shin and foot of a patient lying down, seen from the side, with nothing else in view.
 * [foot] = degrees from neutral: positive toward the shin. [roll] turns the whole image, as a tilted
 * phone does; [flipped] films from the other side.
 */
fun lyingFootPose(foot: Double, roll: Double = 0.0, flipped: Boolean = false, time: Double = 0.0): Pose {
    val r = PI / 180
    val sole = (90 + foot) * r // from "away from the knee" (0) through the ceiling (90) to the knee
    fun place(x: Double, y: Double): Point {
        val fx = if (flipped) -x else x
        return Point(500 + fx * cos(roll * r) - y * sin(roll * r), 500 + fx * sin(roll * r) + y * cos(roll * r))
    }
    return Pose(
        mapOf(
            Joint.RIGHT_KNEE to place(-300.0, 0.0),
            Joint.RIGHT_ANKLE to place(0.0, 0.0),
            Joint.RIGHT_HEEL to place(30.0, 20.0),
            Joint.RIGHT_TOE to place(30 + 150 * cos(sole), 20 - 150 * sin(sole)),
        ),
        time,
        Size(1000.0, 1000.0),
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
        points[Joint.heel(side)] = Point(x * 0.7 - 20, 730.0)
        points[Joint.toe(side)] = Point(x * 0.7 + 80, 730.0)
        // The forefoot level, as the foot detector would see it.
        points[Joint.bigToe(side)] = Point(x * 0.7 - (if (x > 0) 15 else -15), 735.0)
        points[Joint.smallToe(side)] = Point(x * 0.7 + (if (x > 0) 15 else -15), 735.0)
    }
    return Pose(points, time)
}

fun Pose.with(joint: Joint, point: Point?): Pose =
    copy(points = if (point == null) points - joint else points + (joint to point))
