package one.kinesia.motion.camera

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.toList
import one.kinesia.motion.Pose
import one.kinesia.motion.PoseProvider

/**
 * Poses from a video file, with the same MediaPipe model as the live camera.
 * For validating against a goniometer and for replaying a recorded session.
 *
 * Frames are read at [framesPerSecond], as fast as the phone allows (not in real time).
 * Timestamps are the frame's position in the video, in seconds.
 */
public class VideoPoseProvider(
    context: Context,
    public val uri: Uri,
    public val framesPerSecond: Double = 24.0,
    /** true when the video itself is a mirror image (some selfie recordings). */
    public val mirrored: Boolean = false,
    public val minimumConfidence: Double = 0.3,
    private val modelAssetPath: String = DEFAULT_POSE_MODEL,
    /** Poses also carry MediaPipe's 3D points. */
    public val world: Boolean = false,
) : PoseProvider {

    private val context = context.applicationContext

    init {
        require(framesPerSecond > 0) { "framesPerSecond must be positive" }
    }

    override fun poses(): Flow<Pose> = flow {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            PoseDetector(context, modelAssetPath, minimumConfidence, world).use { detector ->
                var frame = 0L
                while (true) {
                    val timeMs = (frame * 1000 / framesPerSecond).toLong()
                    if (timeMs > durationMs) break
                    currentCoroutineContext().ensureActive()
                    val bitmap = retriever.getFrameAtTime(timeMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
                    if (bitmap != null) {
                        val argb = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)
                        // MediaPipe needs strictly increasing timestamps; +1 keeps frame 0 valid.
                        detector.detect(argb, timeMs + 1, mirrored)?.let { emit(it.copy(timestamp = timeMs / 1000.0)) }
                    }
                    frame += 1
                }
            }
        } finally {
            retriever.release()
        }
    }.flowOn(Dispatchers.Default)

    /** Every pose in the video at once. */
    public suspend fun readAll(): List<Pose> = poses().toList()
}
