package one.kinesia.motion

import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PoseProviderTest {
    @Test fun deliversEveryPoseInOrder() = runTest {
        val recording = (0 until 5).map { elbowPose(it * 10.0, time = it.toDouble()) }
        val received = RecordedPoseProvider(recording).poses().map { it.timestamp }.toList()
        assertEquals(listOf(0.0, 1.0, 2.0, 3.0, 4.0), received)
    }

    @Test fun stopsWhenTheConsumerStops() = runTest {
        val received = RecordedPoseProvider(oneRep(130.0)).poses().take(2).toList()
        assertEquals(2, received.size)
    }

    @Test fun realTimeWaitsBetweenPoses() = runTest {
        val recording = (0 until 3).map { elbowPose(0.0, time = it * 0.5) }
        RecordedPoseProvider(recording, realTime = true).poses().collect()
        assertEquals(1000, currentTime)
    }

    @Test fun feedsTheEngineEndToEnd() = runTest {
        val engine = RepEngine(ExerciseLibrary.elbowFlexion, BodySide.RIGHT).also { it.smoothing = 1.0 }
        val provider = RecordedPoseProvider(oneRep(120.0) + oneRep(130.0, startingAt = 2.0))

        provider.poses().collect { engine.process(it) }

        assertEquals(2, engine.count)
    }
}
