package one.kinesia.motion.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import one.kinesia.motion.Pose
import one.kinesia.motion.PoseProvider
import java.util.concurrent.Executors

/**
 * Live poses from the phone camera, using MediaPipe's pose landmarker.
 *
 * - The camera turns on when someone collects [poses] and off when they stop.
 * - Front camera: frames are mirrored like the preview and sides un-mirrored here,
 *   so points line up with the preview and poses carry the patient's real left/right.
 * - Pass [previewSurface] (e.g. `previewView.surfaceProvider`) to show the live image.
 * - One collection at a time. The app asks for the CAMERA permission before collecting.
 * - [world] = true: poses also carry MediaPipe's 3D points, so angles hold when the patient
 *   isn't square to the camera. MediaPipe computes them anyway, so it costs almost nothing.
 * - [feet] = true: poses also carry the big and small toe, found by RTMPose on the crop of the
 *   legs. Only for the exercises that need them ([one.kinesia.motion.ExerciseDefinition.needsFootDetector]):
 *   it runs a second model on every frame.
 */
public class CameraPoseProvider(
    context: Context,
    private val lifecycleOwner: LifecycleOwner,
    public val camera: Camera = Camera.FRONT,
    public val minimumConfidence: Double = 0.3,
    private val previewSurface: Preview.SurfaceProvider? = null,
    private val modelAssetPath: String = DEFAULT_POSE_MODEL,
    public val world: Boolean = false,
    public val feet: Boolean = false,
) : PoseProvider {

    public enum class Camera { FRONT, BACK }

    private val context = context.applicationContext

    override fun poses(): Flow<Pose> = callbackFlow {
        val analysisThread = Executors.newSingleThreadExecutor()
        val mainThread = ContextCompat.getMainExecutor(context)
        val detector = PoseDetector(context, modelAssetPath, minimumConfidence, world)
        val footDetector = if (feet) FootDetector(context) else null
        val mirrored = camera == Camera.FRONT

        val analysis = ImageAnalysis.Builder()
            // If we fall behind, old frames are useless: keep only the newest.
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        analysis.setAnalyzer(analysisThread) { image ->
            image.use {
                val bitmap = it.uprightBitmap(mirrored)
                detector.detect(bitmap, it.imageInfo.timestamp / 1_000_000, mirrored)?.let { pose ->
                    trySend(footDetector?.add(bitmap, pose, mirrored) ?: pose)
                }
            }
        }
        val useCases = listOfNotNull<UseCase>(
            analysis,
            previewSurface?.let { surface -> Preview.Builder().build().also { it.setSurfaceProvider(surface) } },
        )

        var cameraProvider: ProcessCameraProvider? = null
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider
                val selector = if (camera == Camera.FRONT) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, *useCases.toTypedArray())
            } catch (error: Exception) {
                close(error)
            }
        }, mainThread)

        awaitClose {
            analysis.clearAnalyzer()
            mainThread.execute { cameraProvider?.unbind(*useCases.toTypedArray()) }
            // Queued after any frame still being analyzed.
            analysisThread.execute {
                detector.close()
                footDetector?.close()
            }
            analysisThread.shutdown()
        }
    }.conflate()

    public companion object {
        public fun isAuthorized(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
}

/** The frame as an upright ARGB bitmap, mirrored when asked (to match a selfie preview). */
internal fun ImageProxy.uprightBitmap(mirrored: Boolean): Bitmap {
    val source = toBitmap()
    val rotation = imageInfo.rotationDegrees
    if (rotation == 0 && !mirrored) return source
    val matrix = Matrix().apply {
        postRotate(rotation.toFloat())
        if (mirrored) postScale(-1f, 1f)
    }
    return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
}
