//
// RTMPoseFoot.kt
// KinesiaMotion
//
// Created by Deiby Mejia Ruiz on 17/12/26.
//
// What goes around RTMPose-s (MMPose, Halpe's 26 points) to find the big and small toe: the crop
// it looks at, its input and how to read its output. Running the model is the camera module's job
// (ONNX Runtime with `end2end.onnx`); this part is pure math, the same as in the iOS SDK.
//

package one.kinesia.motion

import kotlin.math.max
import kotlin.math.min

public object RTMPoseFoot {
    /** The model's input, in pixels: 192 wide, 256 high, RGB, channels first. */
    public const val INPUT_WIDTH: Int = 192
    public const val INPUT_HEIGHT: Int = 256

    /** Points per person in Halpe's set. */
    public const val KEYPOINT_COUNT: Int = 26

    /** SimCC bins per input pixel: the x output has 384 bins, the y output 512. */
    public const val SPLIT_RATIO: Double = 2.0

    /** Normalization of each channel (R, G, B) before the model: (value − mean) / std. */
    public val MEAN: FloatArray = floatArrayOf(123.675f, 116.28f, 103.53f)
    public val STD: FloatArray = floatArrayOf(58.395f, 57.12f, 57.375f)

    /** Below this score a toe is left out, like any other unsure point. */
    public const val MINIMUM_SCORE: Double = 0.3

    /** Halpe's index of each toe the SDK takes. The heel stays the body detector's. */
    internal val toes: List<Pair<Joint, Int>> = listOf(
        Joint.LEFT_BIG_TOE to 20, Joint.RIGHT_BIG_TOE to 21, Joint.LEFT_SMALL_TOE to 22, Joint.RIGHT_SMALL_TOE to 23,
    )

    /** One point of the model's output, in the input's pixels, with its score. */
    public data class Keypoint(val x: Double, val y: Double, val score: Double)

    /** A rectangle in image pixels. */
    public data class Box(val x: Double, val y: Double, val width: Double, val height: Double) {
        public val midX: Double get() = x + width / 2
        public val midY: Double get() = y + height / 2

        public fun contains(point: Point): Boolean =
            point.x >= x && point.x <= x + width && point.y >= y && point.y <= y + height
    }

    /** The part of the image the model sees, with the input's shape (3:4). */
    public class Crop(around: Box, padding: Double = 1.25) {
        /** In image pixels. */
        public val rect: Box

        init {
            // As MMPose does before RTMPose (TopDownGetBboxCenterScale, padding 1.25).
            var width = around.width * padding
            var height = around.height * padding
            val aspect = INPUT_WIDTH.toDouble() / INPUT_HEIGHT
            if (width > height * aspect) height = width / aspect else width = height * aspect
            rect = Box(around.midX - width / 2, around.midY - height / 2, width, height)
        }

        /** A point of the input (0..192, 0..256) in image pixels. */
        public fun imagePoint(x: Double, y: Double): Point = Point(
            rect.x + x * rect.width / INPUT_WIDTH,
            rect.y + y * rect.height / INPUT_HEIGHT,
        )
    }

    /**
     * The box around both lower legs: knees, ankles, heels and toe tips that are in view.
     * null without a knee and an ankle, the least that tells where the legs are.
     */
    public fun legBox(pose: Pose): Box? {
        val hasKnee = pose[Joint.LEFT_KNEE] != null || pose[Joint.RIGHT_KNEE] != null
        val hasAnkle = pose[Joint.LEFT_ANKLE] != null || pose[Joint.RIGHT_ANKLE] != null
        if (!hasKnee || !hasAnkle) return null
        val points = listOf(
            Joint.LEFT_KNEE, Joint.RIGHT_KNEE, Joint.LEFT_ANKLE, Joint.RIGHT_ANKLE,
            Joint.LEFT_HEEL, Joint.RIGHT_HEEL, Joint.LEFT_TOE, Joint.RIGHT_TOE,
        ).mapNotNull { pose[it] }
        val minX = points.minOf { it.x }
        val maxX = points.maxOf { it.x }
        val minY = points.minOf { it.y }
        val maxY = points.maxOf { it.y }
        // Toes stick out past the landmarks: give the feet room on every side.
        val margin = max(maxX - minX, maxY - minY) * 0.1
        return Box(minX - margin, minY - margin, maxX - minX + 2 * margin, maxY - minY + 2 * margin)
    }

    /**
     * Reads the SimCC output: for each point, the strongest bin along x and along y. The score is
     * the weaker of the two peaks, as MMPose does. [simccX] holds 26 × 384 values, [simccY] 26 × 512.
     */
    public fun decode(simccX: FloatArray, simccY: FloatArray): List<Keypoint> {
        val binsX = (INPUT_WIDTH * SPLIT_RATIO).toInt()
        val binsY = (INPUT_HEIGHT * SPLIT_RATIO).toInt()
        if (simccX.size < KEYPOINT_COUNT * binsX || simccY.size < KEYPOINT_COUNT * binsY) return emptyList()
        return (0 until KEYPOINT_COUNT).map { k ->
            val (ix, vx) = peak(simccX, k * binsX, binsX)
            val (iy, vy) = peak(simccY, k * binsY, binsY)
            Keypoint(ix / SPLIT_RATIO, iy / SPLIT_RATIO, min(vx, vy).toDouble())
        }
    }

    /**
     * The pose with the toes the model found. [mirrored]: the image the model saw is flipped
     * (front camera), so its "left" is the patient's right. Unsure toes are left out.
     */
    public fun adding(keypoints: List<Keypoint>, crop: Crop, pose: Pose, mirrored: Boolean = false): Pose {
        val points = pose.points.toMutableMap()
        val confidence = pose.confidence.toMutableMap()
        for ((joint, index) in toes) {
            if (index >= keypoints.size) continue
            val point = keypoints[index]
            val target = if (mirrored) joint.mirrored else joint
            points.remove(target)
            confidence.remove(target)
            if (point.score < MINIMUM_SCORE) continue
            points[target] = crop.imagePoint(point.x, point.y)
            confidence[target] = min(1.0, point.score)
        }
        return pose.copy(points = points, confidence = confidence)
    }

    private fun peak(values: FloatArray, start: Int, count: Int): Pair<Int, Float> {
        var best = 0
        var value = Float.NEGATIVE_INFINITY
        for (i in 0 until count) {
            if (values[start + i] > value) {
                value = values[start + i]
                best = i
            }
        }
        return best to value
    }
}
