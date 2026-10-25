package one.kinesia.motion

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.max

/**
 * Anything that produces poses: a live camera, a recording, a test.
 *
 * Collect the flow. When the collector stops (cancels or leaves the scope),
 * the provider releases whatever it was using (e.g. turns the camera off).
 */
public fun interface PoseProvider {
    /** A fresh, cold flow of poses. Every collection starts a new stream. */
    public fun poses(): Flow<Pose>
}

/** Replays a list of poses. For tests, demos without a camera, and debugging recorded sessions. */
public class RecordedPoseProvider(
    public val recording: List<Pose>,
    /** true = wait between poses using their timestamps (looks live). false = as fast as possible. */
    public val realTime: Boolean = false,
) : PoseProvider {
    override fun poses(): Flow<Pose> = flow {
        var previous: Double? = null
        for (pose in recording) {
            val last = previous
            if (realTime && last != null) {
                delay((max(0.0, pose.timestamp - last) * 1000).toLong())
            }
            previous = pose.timestamp
            emit(pose)
        }
    }
}
