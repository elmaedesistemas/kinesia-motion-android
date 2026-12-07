//
//  FaceDetector.kt
//  KinesiaMotion (Android) · kinesia-motion-camera
//
//  Created by Deiby Mejia Ruiz on 5/12/26.
//
//  MediaPipe Face Landmarker in video mode: one upright bitmap in, one FaceFrame out.
//  A Hand Landmarker runs every few frames to tell whether a hand is over the face.
//

package one.kinesia.motion.camera

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import one.kinesia.motion.FaceFrame
import one.kinesia.motion.FaceLandmark
import one.kinesia.motion.Point
import one.kinesia.motion.Size

/** The face model bundled with this module. */
public const val DEFAULT_FACE_MODEL: String = "face_landmarker.task"

/** The hand model bundled with this module, for [FaceFrame.isHandOverFace]. */
public const val DEFAULT_HAND_MODEL: String = "hand_landmarker.task"

/**
 * MediaPipe Face Landmarker in video mode. Copies the mesh points [FaceLandmark.used] lists, all
 * 52 blendshapes and, for drawing, the whole mesh and the image size. Not thread-safe: use it from one thread and [close] it there.
 *
 * [handModelAssetPath]: null, or a model that fails to load, leaves [FaceFrame.isHandOverFace] false.
 */
internal class FaceDetector(context: Context, modelAssetPath: String, handModelAssetPath: String? = DEFAULT_HAND_MODEL) : AutoCloseable {
    private val landmarker = FaceLandmarker.createFromOptions(
        context,
        FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(modelAssetPath).setDelegate(Delegate.CPU).build())
            .setRunningMode(RunningMode.VIDEO)
            .setNumFaces(1)
            .setOutputFaceBlendshapes(true)
            .build(),
    )
    private val hands: HandLandmarker? = handModelAssetPath?.let { path ->
        runCatching {
            HandLandmarker.createFromOptions(
                context,
                HandLandmarker.HandLandmarkerOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath(path).setDelegate(Delegate.CPU).build())
                    .setRunningMode(RunningMode.VIDEO)
                    .setNumHands(2)
                    .build(),
            )
        }.getOrNull()
    }
    private var lastTimestampMs = Long.MIN_VALUE
    /** Counts frames so the hand model runs on one in [HAND_EVERY]; its last answer holds in between. */
    private var frameCount = 0
    private var handOverFace = false

    /**
     * [bitmap] must be upright and ARGB_8888. [mirrored]: it's a mirror image (a selfie preview), so the
     * detector's "left" is the patient's right and sides are swapped. Points stay in that image.
     * Returns null when [timestampMs] doesn't move forward (MediaPipe requires it to).
     */
    fun detect(bitmap: Bitmap, timestampMs: Long, mirrored: Boolean): FaceFrame? {
        if (timestampMs <= lastTimestampMs) return null
        lastTimestampMs = timestampMs

        val image = BitmapImageBuilder(bitmap).build()
        val result = landmarker.detectForVideo(image, timestampMs)
        val timestamp = timestampMs / 1000.0
        val width = bitmap.width.toDouble()
        val height = bitmap.height.toDouble()
        val mesh = result.faceLandmarks().firstOrNull()
            ?: return FaceFrame(emptyMap(), timestamp = timestamp, imageSize = Size(width, height))
        val all = mesh.indices.associateWith { Point(mesh[it].x() * width, mesh[it].y() * height) }
        val points = FaceLandmark.used.filter { it < mesh.size }.associateWith { all.getValue(it) }
        val blendshapes = result.faceBlendshapes().orElse(null)?.firstOrNull().orEmpty()
            .associate { it.categoryName() to it.score().toDouble() }
        if (frameCount++ % HAND_EVERY == 0) handOverFace = isHandOverFace(image, timestampMs, mesh)
        val frame = FaceFrame(points, blendshapes, timestamp, isHandOverFace = handOverFace, mesh = all, imageSize = Size(width, height))
        return if (mirrored) frame.swappingSides() else frame
    }

    /**
     * True when at least [HAND_POINTS_INSIDE] of a hand's 21 points fall inside the face's box.
     * Same rule as iOS. Both models give points normalized to the same image, so they compare directly.
     */
    private fun isHandOverFace(image: MPImage, timestampMs: Long, mesh: List<NormalizedLandmark>): Boolean {
        val hands = hands ?: return false
        val result = runCatching { hands.detectForVideo(image, timestampMs) }.getOrNull() ?: return false
        val minX = mesh.minOf { it.x() }
        val maxX = mesh.maxOf { it.x() }
        val minY = mesh.minOf { it.y() }
        val maxY = mesh.maxOf { it.y() }
        return result.landmarks().any { hand ->
            hand.count { it.x() in minX..maxX && it.y() in minY..maxY } >= HAND_POINTS_INSIDE
        }
    }

    override fun close() {
        landmarker.close()
        hands?.close()
    }

    private companion object {
        const val HAND_EVERY = 3
        const val HAND_POINTS_INSIDE = 3
    }
}
