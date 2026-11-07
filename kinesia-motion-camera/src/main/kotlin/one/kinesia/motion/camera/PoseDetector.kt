package one.kinesia.motion.camera

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import one.kinesia.motion.BlazePose
import one.kinesia.motion.Pose
import one.kinesia.motion.Size

/** The pose model bundled with this module. */
public const val DEFAULT_POSE_MODEL: String = "pose_landmarker_lite.task"

/**
 * MediaPipe Pose Landmarker in video mode: one upright bitmap in, one [Pose] out.
 * Shared by the camera and the video file, so both measure the same way.
 * Not thread-safe: use it from one thread and [close] it there.
 */
internal class PoseDetector(
    context: Context,
    modelAssetPath: String,
    private val minimumConfidence: Double,
    /** Also read MediaPipe's world landmarks, so poses carry 3D points. */
    private val world: Boolean = false,
) : AutoCloseable {
    private val landmarker = PoseLandmarker.createFromOptions(
        context,
        PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetPath(modelAssetPath)
                    .setDelegate(Delegate.CPU)
                    .build(),
            )
            .setRunningMode(RunningMode.VIDEO)
            .setNumPoses(1)
            .build(),
    )
    private var lastTimestampMs = Long.MIN_VALUE

    /**
     * [bitmap] must be upright (already rotated) and ARGB_8888.
     * [mirrored]: the bitmap is a mirror image, like a selfie preview.
     * Returns null when [timestampMs] doesn't move forward (MediaPipe requires it to).
     */
    fun detect(bitmap: Bitmap, timestampMs: Long, mirrored: Boolean): Pose? {
        if (timestampMs <= lastTimestampMs) return null
        lastTimestampMs = timestampMs

        val result = landmarker.detectForVideo(BitmapImageBuilder(bitmap).build(), timestampMs)
        val landmarks = result.landmarks().firstOrNull().orEmpty().map {
            BlazePose.Landmark(
                x = it.x().toDouble(),
                y = it.y().toDouble(),
                confidence = it.visibility().orElse(null)?.toDouble(),
            )
        }
        val worldLandmarks = if (!world) emptyList() else
            result.worldLandmarks().firstOrNull().orEmpty().map {
                BlazePose.WorldLandmark(x = it.x().toDouble(), y = it.y().toDouble(), z = it.z().toDouble())
            }
        return BlazePose.pose(
            landmarks = landmarks,
            imageSize = Size(bitmap.width.toDouble(), bitmap.height.toDouble()),
            timestamp = timestampMs / 1000.0,
            mirrored = mirrored,
            minimumConfidence = minimumConfidence,
            worldLandmarks = worldLandmarks,
        )
    }

    override fun close() {
        landmarker.close()
    }
}
