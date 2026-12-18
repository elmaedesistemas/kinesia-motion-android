//
// FootDetector.kt
// KinesiaMotion
//
// Created by Deiby Mejia Ruiz on 17/12/26.
//
// RTMPose-s (Halpe's 26 points) on ONNX Runtime: finds the big and small toe on the crop of the
// legs that MediaPipe already found. Only for the exercises that need them (ankle inversion and
// eversion), so the rest of the SDK doesn't pay for it.
//

package one.kinesia.motion.camera

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import one.kinesia.motion.Pose
import one.kinesia.motion.RTMPoseFoot
import java.nio.FloatBuffer

/** The foot model bundled with this module. */
public const val DEFAULT_FOOT_MODEL: String = "rtmpose_s_halpe26.onnx"

/**
 * Adds the big and small toe to poses. Not thread-safe: use it from one thread and [close] it there.
 */
internal class FootDetector(context: Context, modelAssetPath: String = DEFAULT_FOOT_MODEL) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val session: OrtSession = environment.createSession(
        context.assets.open(modelAssetPath).use { it.readBytes() },
        OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) },
    )
    private val inputName = session.inputNames.first()
    private val crop = Bitmap.createBitmap(RTMPoseFoot.INPUT_WIDTH, RTMPoseFoot.INPUT_HEIGHT, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(crop)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pixels = IntArray(RTMPoseFoot.INPUT_WIDTH * RTMPoseFoot.INPUT_HEIGHT)
    private val input = FloatBuffer.allocate(3 * pixels.size)

    /**
     * [pose] with the toes found in [bitmap], the same upright image MediaPipe saw.
     * Without the legs in view, the pose comes back as it was.
     */
    fun add(bitmap: Bitmap, pose: Pose, mirrored: Boolean): Pose {
        val box = RTMPoseFoot.legBox(pose) ?: return pose
        val region = RTMPoseFoot.Crop(box)
        draw(bitmap, region.rect)
        fill()
        val shape = longArrayOf(1, 3, RTMPoseFoot.INPUT_HEIGHT.toLong(), RTMPoseFoot.INPUT_WIDTH.toLong())
        OnnxTensor.createTensor(environment, input, shape).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result ->
                val simccX = (result[0].value as Array<*>).first() as Array<*>
                val simccY = (result[1].value as Array<*>).first() as Array<*>
                val keypoints = RTMPoseFoot.decode(flatten(simccX), flatten(simccY))
                return RTMPoseFoot.adding(keypoints, region, pose, mirrored)
            }
        }
    }

    /** The crop, scaled into the model's 192 × 256; what falls outside the image stays black. */
    private fun draw(bitmap: Bitmap, rect: RTMPoseFoot.Box) {
        canvas.drawColor(android.graphics.Color.BLACK)
        val matrix = Matrix().apply {
            postTranslate((-rect.x).toFloat(), (-rect.y).toFloat())
            postScale((RTMPoseFoot.INPUT_WIDTH / rect.width).toFloat(), (RTMPoseFoot.INPUT_HEIGHT / rect.height).toFloat())
        }
        canvas.drawBitmap(bitmap, matrix, paint)
    }

    /** RGB, channels first, normalized as MMPose trained it. */
    private fun fill() {
        crop.getPixels(pixels, 0, RTMPoseFoot.INPUT_WIDTH, 0, 0, RTMPoseFoot.INPUT_WIDTH, RTMPoseFoot.INPUT_HEIGHT)
        val plane = pixels.size
        input.rewind()
        val data = input.array()
        for (i in pixels.indices) {
            val color = pixels[i]
            data[i] = (((color shr 16) and 0xFF) - RTMPoseFoot.MEAN[0]) / RTMPoseFoot.STD[0]
            data[plane + i] = (((color shr 8) and 0xFF) - RTMPoseFoot.MEAN[1]) / RTMPoseFoot.STD[1]
            data[2 * plane + i] = ((color and 0xFF) - RTMPoseFoot.MEAN[2]) / RTMPoseFoot.STD[2]
        }
    }

    private fun flatten(rows: Array<*>): FloatArray {
        val first = rows.firstOrNull() as? FloatArray ?: return FloatArray(0)
        val out = FloatArray(rows.size * first.size)
        rows.forEachIndexed { i, row -> (row as FloatArray).copyInto(out, i * first.size) }
        return out
    }

    override fun close() {
        session.close()
        crop.recycle()
    }
}
