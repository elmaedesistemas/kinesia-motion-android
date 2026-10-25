package one.kinesia.motion

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun makeSession() = MotionSession(ExerciseLibrary.elbowFlexion, BodySide.RIGHT, smoothing = 1.0)

class MotionSessionTest {
    @Test fun runsAProviderToTheEnd() = runTest {
        val session = makeSession()
        session.run(RecordedPoseProvider(oneRep(120.0) + oneRep(130.0, startingAt = 2.0)))

        val snapshot = session.snapshot.value
        assertEquals(2, snapshot.repCount)
        assertTrue(isClose(snapshot.best, 130.0))
        assertTrue(snapshot.isVisible)
        assertFalse(snapshot.isRunning)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun listenersReceiveEventsInOrder() = runTest {
        val session = makeSession()
        val received = mutableListOf<MotionEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { session.events.toList(received) }

        session.run(RecordedPoseProvider(oneRep(120.0)))

        assertEquals(MotionEvent.VisibilityChanged(Visibility(true, emptyList())), received[0])
        assertIs<MotionEvent.RepCompleted>(received[1])
    }

    @Test fun startAndStopInAScope() = runTest {
        val session = makeSession()
        session.start(RecordedPoseProvider(oneRep(120.0)), this)
        testScheduler.advanceUntilIdle()
        assertEquals(1, session.snapshot.value.repCount)

        session.stop()
        assertFalse(session.snapshot.value.isRunning)
    }

    @Test fun reportsWhatIsMissing() {
        val session = makeSession()
        for (frame in 0 until 10) {
            session.process(elbowPose(40.0, time = frame / 24.0))
        }
        assertTrue(session.snapshot.value.isVisible)

        for (frame in 10 until 20) {
            session.process(elbowPose(40.0, time = frame / 24.0).with(Joint.RIGHT_WRIST, null))
        }
        assertFalse(session.snapshot.value.isVisible)
        assertEquals(listOf(Joint.RIGHT_WRIST), session.snapshot.value.missingJoints)
    }

    @Test fun resetClearsTheCount() = runTest {
        val session = makeSession()
        session.run(RecordedPoseProvider(oneRep(130.0)))
        session.reset()

        assertEquals(0, session.snapshot.value.repCount)
        assertEquals(0.0, session.snapshot.value.best)
    }

    @Test fun configureSwitchesExercise() {
        val session = makeSession()
        session.configure(ExerciseLibrary.kneeFlexionStanding, BodySide.LEFT)

        assertEquals("knee.flexion.standing", session.exercise.id)
        assertEquals(listOf(Joint.LEFT_HIP, Joint.LEFT_KNEE, Joint.LEFT_ANKLE), session.snapshot.value.missingJoints)
    }
}

class BaselineTest {
    @Test fun finishesAfterThreeCleanReps() {
        val session = makeSession()
        session.startBaseline()

        val poses = oneRep(110.0) + oneRep(130.0, startingAt = 2.0) + oneRep(120.0, startingAt = 4.0)
        val events = poses.flatMap { session.process(it) }

        assertEquals(3, session.snapshot.value.baseline?.repsDone)
        assertTrue(isClose(session.snapshot.value.baseline?.result, 120.0))
        assertTrue(events.any { it is MotionEvent.BaselineCompleted && isClose(it.value, 120.0) })
    }

    @Test fun rejectedRepsDoNotCount() {
        val session = makeSession()
        session.startBaseline()

        val cheating = oneRep(150.0, upperArm = 60.0)
        val clean = oneRep(100.0, startingAt = 2.0) + oneRep(110.0, startingAt = 4.0) + oneRep(120.0, startingAt = 6.0)
        (cheating + clean).forEach { session.process(it) }

        assertEquals(1, session.snapshot.value.rejectedCount)
        assertTrue(isClose(session.snapshot.value.baseline?.result, 110.0)) // 150 never counted
    }

    @Test fun canFinishEarly() {
        val session = makeSession()
        session.startBaseline()
        (oneRep(100.0) + oneRep(120.0, startingAt = 2.0)).forEach { session.process(it) }

        assertEquals(false, session.snapshot.value.baseline?.isFinished)
        session.finishBaseline()
        assertTrue(isClose(session.snapshot.value.baseline?.result, 110.0))
    }

    @Test fun resultStaysFixedAfterFinishing() {
        val session = makeSession()
        session.startBaseline()
        val poses = oneRep(110.0) + oneRep(120.0, startingAt = 2.0) + oneRep(130.0, startingAt = 4.0) +
            oneRep(160.0, startingAt = 6.0)
        poses.forEach { session.process(it) }

        assertEquals(4, session.snapshot.value.repCount)
        assertTrue(isClose(session.snapshot.value.baseline?.result, 120.0))
    }

    @Test fun cancelClearsIt() {
        val session = makeSession()
        session.startBaseline()
        oneRep(110.0).forEach { session.process(it) }
        session.cancelBaseline()

        assertNull(session.snapshot.value.baseline)
        assertEquals(0, session.snapshot.value.repCount)
    }
}
