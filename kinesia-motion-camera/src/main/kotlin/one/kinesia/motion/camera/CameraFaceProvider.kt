//
//  CameraFaceProvider.kt
//  KinesiaMotion (Android) · kinesia-motion-camera
//
//  Created by Deiby Mejia Ruiz on 5/12/26.
//
//  Live face frames from the phone camera, for facial physio. Same camera handling as CameraPoseProvider.
//

package one.kinesia.motion.camera

import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import one.kinesia.motion.FaceFrame
import one.kinesia.motion.FaceProvider
import java.util.concurrent.Executors

/**
 * Live [FaceFrame]s from the phone camera, using MediaPipe's Face Landmarker.
 *
 * - The camera turns on when someone collects [faces] and off when they stop.
 * - Front camera: frames are mirrored like the preview and sides swapped back here, so points line
 *   up with the preview and frames carry the patient's real left/right.
 * - Frames say whether a hand is over the face ([FaceFrame.isHandOverFace]); pass a null
 *   [handModelAssetPath] to skip that check.
 * - Pass [previewSurface] to show the live image. One collection at a time; the app asks for CAMERA first.
 */
public class CameraFaceProvider(
    context: Context,
    private val lifecycleOwner: LifecycleOwner,
    public val camera: CameraPoseProvider.Camera = CameraPoseProvider.Camera.FRONT,
    private val previewSurface: Preview.SurfaceProvider? = null,
    private val modelAssetPath: String = DEFAULT_FACE_MODEL,
    private val handModelAssetPath: String? = DEFAULT_HAND_MODEL,
) : FaceProvider {

    private val context = context.applicationContext

    override fun faces(): Flow<FaceFrame> = callbackFlow {
        val analysisThread = Executors.newSingleThreadExecutor()
        val mainThread = ContextCompat.getMainExecutor(context)
        val detector = FaceDetector(context, modelAssetPath, handModelAssetPath)
        val mirrored = camera == CameraPoseProvider.Camera.FRONT

        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        analysis.setAnalyzer(analysisThread) { image ->
            image.use {
                val bitmap = it.uprightBitmap(mirrored)
                detector.detect(bitmap, it.imageInfo.timestamp / 1_000_000, mirrored)?.let { frame -> trySend(frame) }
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
                val selector = if (camera == CameraPoseProvider.Camera.FRONT) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, *useCases.toTypedArray())
            } catch (error: Exception) {
                close(error)
            }
        }, mainThread)

        awaitClose {
            analysis.clearAnalyzer()
            mainThread.execute { cameraProvider?.unbind(*useCases.toTypedArray()) }
            analysisThread.execute { detector.close() }
            analysisThread.shutdown()
        }
    }.conflate()
}
