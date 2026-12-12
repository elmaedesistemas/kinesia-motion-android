//
//  FaceEngineTest.kt
//  KinesiaMotion (Android)
//
//  Created by Deiby Mejia Ruiz on 5/12/26.
//
//  Facial movements: rest, symmetry per side, head turns and point-based measures. Same cases as iOS.
//

package one.kinesia.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A face looking at the camera, 200 px between the outer eye corners, patient's left on the image's
 * right. [turn] slides the nose (eye spans), [tilt] lifts the left eye corner, nostril lifts in px.
 */
private fun face(
    time: Double,
    blendshapes: Map<String, Double> = emptyMap(),
    turn: Double = 0.0,
    tilt: Double = 0.0,
    nostrilLeft: Double = 0.0,
    nostrilRight: Double = 0.0,
    cornerInLeft: Double = 0.0,
    cornerInRight: Double = 0.0,
    hand: Boolean = false,
) = FaceFrame(
    points = mapOf(
        FaceLandmark.LEFT_EYE_OUTER to Point(300.0, 300.0 - tilt),
        FaceLandmark.RIGHT_EYE_OUTER to Point(100.0, 300.0),
        FaceLandmark.LEFT_EYE_INNER to Point(240.0, 300.0),
        FaceLandmark.RIGHT_EYE_INNER to Point(160.0, 300.0),
        FaceLandmark.NOSE_TIP to Point(200.0 + turn * 200, 380.0),
        FaceLandmark.LEFT_NOSTRIL to Point(225.0, 400.0 - nostrilLeft),
        FaceLandmark.RIGHT_NOSTRIL to Point(175.0, 400.0 - nostrilRight),
        FaceLandmark.UPPER_LIP to Point(200.0, 440.0),
        FaceLandmark.LEFT_MOUTH_CORNER to Point(250.0 - cornerInLeft, 450.0),
        FaceLandmark.RIGHT_MOUTH_CORNER to Point(150.0 + cornerInRight, 450.0),
    ),
    blendshapes = blendshapes,
    timestamp = time,
    isHandOverFace = hand,
)

private fun smile(time: Double, left: Double, right: Double, turn: Double = 0.0) =
    face(time, mapOf("mouthSmileLeft" to left, "mouthSmileRight" to right), turn)

/** 1 s of rest, then a smile that rises to (left, right) and comes back, at 30 FPS. */
private fun restThenSmile(left: Double, right: Double, restLeft: Double = 0.02, restRight: Double = 0.02): List<FaceFrame> {
    val frames = (0 until 30).map { smile(it / 30.0, restLeft, restRight) }.toMutableList()
    val shape = listOf(0.0, 0.3, 0.6, 0.9, 1.0, 1.0, 1.0, 1.0, 0.9, 0.6, 0.3, 0.0)
    shape.forEachIndexed { i, k -> frames += smile(1 + i / 30.0, restLeft + k * left, restRight + k * right) }
    return frames
}

class FaceEngineTest {
    @Test fun learnsTheRestFirst() {
        val engine = FaceEngine(FaceLibrary.smile)
        val events = (0 until 20).flatMap { engine.process(smile(it / 30.0, 0.02, 0.02)) }
        assertTrue(FaceEvent.RestReady in events)
        assertTrue(engine.isRestReady)
    }

    @Test fun symmetricSmileIsAbout100() {
        val engine = FaceEngine(FaceLibrary.smile)
        restThenSmile(0.8, 0.78).forEach { engine.process(it) }
        val rep = assertNotNull(engine.reps.firstOrNull())
        assertTrue(rep.symmetry > 95)
        assertNull(rep.weaker)
    }

    @Test fun oneSidedSmileShowsTheWeakerSide() {
        val engine = FaceEngine(FaceLibrary.smile)
        restThenSmile(0.2, 0.6).forEach { engine.process(it) }
        val rep = assertNotNull(engine.reps.firstOrNull())
        assertTrue(abs(rep.symmetry - 33.3) < 1)
        assertEquals(BodySide.LEFT, rep.weaker)
    }

    @Test fun restingBiasDoesNotCountAsAsymmetry() {
        val engine = FaceEngine(FaceLibrary.smile)
        restThenSmile(0.6, 0.6, restLeft = 0.25, restRight = 0.05).forEach { engine.process(it) }
        assertTrue(assertNotNull(engine.reps.firstOrNull()).symmetry > 95)
    }

    @Test fun smallMovementsDoNotCount() {
        val engine = FaceEngine(FaceLibrary.smile)
        restThenSmile(0.25, 0.25).forEach { engine.process(it) }
        assertTrue(engine.reps.isEmpty())
    }

    @Test fun turnedHeadIsSkipped() {
        val engine = FaceEngine(FaceLibrary.smile)
        (0 until 30).forEach { engine.process(smile(it / 30.0, 0.02, 0.02)) }
        val events = (0 until 12).flatMap { engine.process(smile(1 + it / 30.0, if (it < 8) 0.8 else 0.02, 0.1, turn = 0.3)) }
        assertTrue(FaceEvent.HeadTurnChanged(true) in events)
        assertTrue(engine.reps.isEmpty())
        assertNull(engine.current)
    }

    @Test fun tiltedHeadIsSkipped() {
        val engine = FaceEngine(FaceLibrary.smile)
        val events = engine.process(face(0.0, mapOf("mouthSmileLeft" to 0.0, "mouthSmileRight" to 0.0), tilt = 40.0))
        assertTrue(FaceEvent.HeadTurnChanged(true) in events)
    }

    @Test fun faceLeavingIsReported() {
        val engine = FaceEngine(FaceLibrary.smile)
        engine.process(smile(0.0, 0.0, 0.0))
        val events = engine.process(FaceFrame(emptyMap(), timestamp = 0.1))
        assertTrue(FaceEvent.FaceVisibilityChanged(false) in events)
    }

    @Test fun noseWrinkleFromPoints() {
        val engine = FaceEngine(FaceLibrary.noseWrinkle)
        (0 until 30).forEach { engine.process(face(it / 30.0)) }
        listOf(0.0, 4.0, 8.0, 12.0, 12.0, 12.0, 12.0, 8.0, 4.0, 0.0).forEachIndexed { i, lift ->
            engine.process(face(1 + i / 30.0, nostrilLeft = lift, nostrilRight = lift / 4))
        }
        val rep = assertNotNull(engine.reps.firstOrNull())
        assertEquals(BodySide.RIGHT, rep.weaker)
        assertTrue(rep.symmetry < 40)
    }

    /** Left palsy (patient video, 5/12/26): the healthy right corner moves in and pushes the weak left one out. */
    @Test fun puckerAgainstTheMidline() {
        val engine = FaceEngine(FaceLibrary.lipPucker)
        (0 until 30).forEach { engine.process(face(it / 30.0)) }
        listOf(0.0, 4.0, 8.0, 12.0, 14.0, 14.0, 14.0, 12.0, 8.0, 4.0, 0.0).forEachIndexed { i, k ->
            engine.process(face(1 + i / 30.0, cornerInLeft = -k / 2, cornerInRight = k))
        }
        val rep = assertNotNull(engine.reps.firstOrNull())
        assertEquals(BodySide.LEFT, rep.weaker)
        assertTrue(rep.symmetry < 10)
    }

    @Test fun handOverFaceMarksTheRepAssisted() {
        val engine = FaceEngine(FaceLibrary.smile)
        (0 until 30).forEach { engine.process(smile(it / 30.0, 0.02, 0.02)) }
        val events = mutableListOf<FaceEvent>()
        listOf(0.0, 0.3, 0.6, 0.9, 1.0, 1.0, 0.9, 0.6, 0.3, 0.0).forEachIndexed { i, k ->
            val frame = face(1 + i / 30.0, mapOf("mouthSmileLeft" to 0.02 + 0.6 * k, "mouthSmileRight" to 0.02 + 0.8 * k), hand = i == 4)
            events += engine.process(frame)
        }
        assertTrue(FaceEvent.HandOverFaceChanged(true) in events)
        val rep = assertNotNull(engine.reps.firstOrNull())
        assertTrue(rep.assisted)
        assertNull(engine.averageSymmetry)
    }

    @Test fun swappingSidesForAMirrorImage() {
        val frame = face(0.0, mapOf("mouthSmileLeft" to 0.8, "mouthSmileRight" to 0.1, "jawOpen" to 0.3))
        val swapped = frame.swappingSides()
        assertEquals(0.8, swapped.blendshapes["mouthSmileRight"])
        assertEquals(0.1, swapped.blendshapes["mouthSmileLeft"])
        assertEquals(0.3, swapped.blendshapes["jawOpen"])
        assertEquals(frame[FaceLandmark.LEFT_EYE_OUTER], swapped[FaceLandmark.RIGHT_EYE_OUTER])
        assertEquals(frame[FaceLandmark.NOSE_TIP], swapped[FaceLandmark.NOSE_TIP])
    }

    /** The sheet's movements read from per-side coefficients: a weak left side shows up in each. */
    @Test
    fun sheetMovementsShowTheWeakerSide() {
        val shape = listOf(0.0, 0.3, 0.6, 0.9, 1.0, 1.0, 1.0, 1.0, 0.9, 0.6, 0.3, 0.0)
        for (movement in listOf(FaceLibrary.browDown, FaceLibrary.upperLipRaise, FaceLibrary.closedSmile,
            FaceLibrary.lowerLipDown, FaceLibrary.pout, FaceLibrary.lipPress)) {
            val signal = movement.signal as FaceSignal.Blendshape
            val engine = FaceEngine(movement)
            val frames = (0 until 30).map { face(it / 30.0, mapOf(signal.left to 0.02, signal.right to 0.02)) }.toMutableList()
            shape.forEachIndexed { i, k -> frames += face(1 + i / 30.0, mapOf(signal.left to 0.02 + k * 0.2, signal.right to 0.02 + k * 0.6)) }
            frames.forEach { engine.process(it) }
            val rep = assertNotNull(engine.reps.firstOrNull(), movement.id)
            assertTrue(abs(rep.symmetry - 33.3) < 1, movement.id)
            assertEquals(BodySide.LEFT, rep.weaker, movement.id)
        }
    }

    // Counted side (rehab exercises)

    /** Training the left side: the right side smiling alone doesn't count. */
    @Test fun countedSideIgnoresTheOtherSide() {
        val engine = FaceEngine(FaceLibrary.smile).apply { countedSide = BodySide.LEFT }
        restThenSmile(0.2, 0.6).forEach { engine.process(it) }
        assertTrue(engine.reps.isEmpty())
    }

    @Test fun countedSideCountsItsOwnMovement() {
        val engine = FaceEngine(FaceLibrary.smile).apply { countedSide = BodySide.LEFT }
        restThenSmile(0.6, 0.2).forEach { engine.process(it) }
        val rep = assertNotNull(engine.reps.firstOrNull())
        assertEquals(BodySide.RIGHT, rep.weaker)
    }

    @Test fun withoutCountedSideEitherSideCounts() {
        val engine = FaceEngine(FaceLibrary.smile)
        restThenSmile(0.2, 0.6).forEach { engine.process(it) }
        assertEquals(1, engine.reps.size)
    }

    @Test fun libraryIdsAreUnique() {
        val ids = FaceLibrary.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(11, FaceLibrary.all.size)
        assertEquals(FaceLibrary.smile, FaceLibrary.movement("face.smile"))
    }

    // Guided attempts (symmetry test)

    /** A guided engine that just learned its rest (20 frames): the first attempt starts on the next frame. */
    private fun guided() = FaceEngine(FaceLibrary.smile).apply {
        guide = FaceGuide(move = 1.0, relax = 0.5)
        (0 until 20).forEach { process(smile(it / 30.0, 0.02, 0.02)) }
    }

    /** One attempt from [start], 1 s long, rising to (left, right) and back. */
    private fun FaceEngine.attempt(start: Double, left: Double, right: Double): List<FaceEvent> =
        (0..31).flatMap { i ->
            val k = sin(i / 31.0 * PI)
            process(smile(start + i / 30.0, 0.02 + k * left, 0.02 + k * right))
        }

    @Test fun guidedAttemptMeasuresASmallMovement() {
        val engine = guided()
        // Well under `high` (0.3 for the smile): counting by thresholds would drop it.
        val events = engine.attempt(1.0, 0.08, 0.16)
        assertEquals(FaceEvent.AttemptStarted, events.first())
        val rep = assertNotNull(engine.reps.firstOrNull())
        assertFalse(rep.isStill)
        assertEquals(BodySide.LEFT, rep.weaker)
        assertTrue(abs(rep.symmetry - 50) < 5)
    }

    @Test fun guidedWeakSideThatDoesNotMoveIsZero() {
        val engine = guided()
        engine.attempt(1.0, -0.01, 0.4)
        val rep = assertNotNull(engine.reps.firstOrNull())
        assertEquals(0.0, rep.symmetry)
        assertTrue(rep.left < 0.001)
        assertEquals(BodySide.LEFT, rep.weaker)
        assertEquals(0.0, engine.averageSymmetry)
    }

    @Test fun guidedAttemptWithoutMovementIsStill() {
        val engine = guided()
        engine.attempt(1.0, -0.02, 0.01)
        val rep = assertNotNull(engine.reps.firstOrNull())
        assertTrue(rep.isStill)
        // Each side's largest change: the left only went below its rest, so it stays at about 0.
        assertTrue(abs(rep.left) < 0.001)
        assertNull(rep.weaker)
        assertNull(engine.averageSymmetry)
    }

    @Test fun guidedAttemptsFollowTheClock() {
        val engine = guided()
        engine.attempt(1.0, 0.3, 0.3)
        // Relaxing: no attempt starts before `relax` is over.
        val early = engine.process(smile(2.2, 0.02, 0.02))
        assertFalse(FaceEvent.AttemptStarted in early)
        val next = engine.attempt(2.6, 0.3, 0.3)
        assertEquals(FaceEvent.AttemptStarted, next.first())
        assertEquals(2, engine.reps.size)
    }

    @Test fun guidedAttemptWithTheHeadTurnedIsDoneAgain() {
        val engine = guided()
        val events = engine.process(smile(1.0, 0.02, 0.02)).toMutableList()
        (1..30).forEach { events += engine.process(smile(1 + it / 30.0, 0.3, 0.3, turn = 0.3)) }
        events += engine.process(smile(2.1, 0.02, 0.02))
        assertTrue(FaceEvent.AttemptStarted in events)
        assertTrue(engine.reps.isEmpty())
    }
}
