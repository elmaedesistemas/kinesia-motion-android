//
//  FaceDetector.kt
//  KinesiaMotion (Android) · kinesia-motion-camera
//
//  Created by Deiby Mejia Ruiz on 5/12/26.
//
//  MediaPipe Face Landmarker in video mode: one upright bitmap in, one FaceFrame out.
//

package one.kinesia.motion.camera

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import one.kinesia.motion.FaceFrame
import one.kinesia.motion.FaceLandmark
import one.kinesia.motion.Point

/** The face model bundled with this module. */
public const val DEFAULT_FACE_MODEL: String = "face_landmarker.task"

/**
 * MediaPipe Face Landmarker in video mode. Copies the mesh points [FaceLandmark.used] lists and all
 * 52 blendshapes. Not thread-safe: use it from one thread and [close] it there.
 */
internal class FaceDetector(context: Context, modelAssetPath: String) : AutoCloseable {
    private val landmarker = FaceLandmarker.createFromOptions(
        context,
        FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(modelAssetPath).setDelegate(Delegate.CPU).build())
            .setRunningMode(RunningMode.VIDEO)
            .setNumFaces(1)
            .setOutputFaceBlendshapes(true)
            .build(),
    )
    private var lastTimestampMs = Long.MIN_VALUE

    /**
     * [bitmap] must be upright and ARGB_8888. [mirrored]: it's a mirror image (a selfie preview), so the
     * detector's "left" is the patient's right and sides are swapped. Points stay in that image.
     * Returns null when [timestampMs] doesn't move forward (MediaPipe requires it to).
     */
    fun detect(bitmap: Bitmap, timestampMs: Long, mirrored: Boolean): FaceFrame? {
        if (timestampMs <= lastTimestampMs) return null
        lastTimestampMs = timestampMs

        val result = landmarker.detectForVideo(BitmapImageBuilder(bitmap).build(), timestampMs)
        val timestamp = timestampMs / 1000.0
        val mesh = result.faceLandmarks().firstOrNull() ?: return FaceFrame(emptyMap(), timestamp = timestamp)
        val width = bitmap.width.toDouble()
        val height = bitmap.height.toDouble()
        val points = FaceLandmark.used.filter { it < mesh.size }.associateWith {
            Point(mesh[it].x() * width, mesh[it].y() * height)
        }
        val blendshapes = result.faceBlendshapes().orElse(null)?.firstOrNull().orEmpty()
            .associate { it.categoryName() to it.score().toDouble() }
        val frame = FaceFrame(points, blendshapes, timestamp)
        return if (mirrored) frame.swappingSides() else frame
    }

    override fun close() {
        landmarker.close()
    }
}
