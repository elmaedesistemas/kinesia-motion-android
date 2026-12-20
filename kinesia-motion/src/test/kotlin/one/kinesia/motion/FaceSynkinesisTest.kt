//
//  FaceSynkinesisTest.kt
//  KinesiaMotion (Android)
//
//  Created by Deiby Mejia Ruiz on 20/12/26.
//
//  Synkinesis (eye closing with the mouth, mouth pulling with the eyes) and how far each eye closes.
//  Same cases as iOS (FaceSynkinesisTests.swift).
//

package one.kinesia.motion

import kotlin.math.abs
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A face looking at the camera, 200 px between the outer eye corners, with eye lids: each eye is 60 px
 * wide and 18 px open at rest. [closeLeft]/[closeRight] shut each eye by a share of that (1 = lids touch),
 * [cornerUpLeft] lifts the left mouth corner (pixels). The patient's left is on the image's right.
 */
private fun lidFace(
    time: Double,
    blendshapes: Map<String, Double>,
    closeLeft: Double = 0.0,
    closeRight: Double = 0.0,
    cornerUpLeft: Double = 0.0,
): FaceFrame {
    val gapLeft = 9 * (1 - closeLeft)
    val gapRight = 9 * (1 - closeRight)
    return FaceFrame(
        points = mapOf(
            FaceLandmark.LEFT_EYE_OUTER to Point(300.0, 300.0),
            FaceLandmark.RIGHT_EYE_OUTER to Point(100.0, 300.0),
            FaceLandmark.LEFT_EYE_INNER to Point(240.0, 300.0),
            FaceLandmark.RIGHT_EYE_INNER to Point(160.0, 300.0),
            FaceLandmark.LEFT_EYE_TOP to Point(270.0, 300.0 - gapLeft),
            FaceLandmark.LEFT_EYE_BOTTOM to Point(270.0, 300.0 + gapLeft),
            FaceLandmark.RIGHT_EYE_TOP to Point(130.0, 300.0 - gapRight),
            FaceLandmark.RIGHT_EYE_BOTTOM to Point(130.0, 300.0 + gapRight),
            FaceLandmark.NOSE_TIP to Point(200.0, 380.0),
            FaceLandmark.LEFT_NOSTRIL to Point(225.0, 400.0),
            FaceLandmark.RIGHT_NOSTRIL to Point(175.0, 400.0),
            FaceLandmark.UPPER_LIP to Point(200.0, 440.0),
            FaceLandmark.LEFT_MOUTH_CORNER to Point(250.0, 450.0 - cornerUpLeft),
            FaceLandmark.RIGHT_MOUTH_CORNER to Point(150.0, 450.0),
        ),
        blendshapes = blendshapes,
        timestamp = time,
    )
}

private val shape = listOf(0.0, 0.3, 0.6, 0.9, 1.0, 1.0, 1.0, 1.0, 0.9, 0.6, 0.3, 0.0)

/** 1 s of rest, then a smile of (left, right) while each eye closes by its share (scaled with the smile). */
private fun smileFrames(left: Double, right: Double, closeLeft: Double, closeRight: Double, blinkAt: Int? = null): List<FaceFrame> {
    val frames = (0 until 30).map {
        lidFace(it / 30.0, mapOf("mouthSmileLeft" to 0.02, "mouthSmileRight" to 0.02))
    }.toMutableList()
    shape.forEachIndexed { i, k ->
        val blink = i == blinkAt
        frames += lidFace(
            1 + i / 30.0,
            mapOf("mouthSmileLeft" to 0.02 + k * left, "mouthSmileRight" to 0.02 + k * right),
            closeLeft = if (blink) 1.0 else k * closeLeft,
            closeRight = if (blink) 1.0 else k * closeRight,
        )
    }
    return frames
}

class FaceSynkinesisTest {
    @Test
    fun smileWatchesTheEyeAndEyeClosureTheMouth() {
        assertEquals(FaceRegion.EYE, FaceLibrary.smile.watches)
        assertEquals(FaceRegion.EYE, FaceLibrary.lipPucker.watches)
        assertEquals(FaceRegion.EYE, FaceLibrary.noseWrinkle.watches)
        assertEquals(FaceRegion.MOUTH, FaceLibrary.eyeClosure.watches)
        assertEquals(FaceRegion.MOUTH, FaceLibrary.browRaise.watches)
    }

    /** Synkinesis: the weak side smiles less, but its eye closes while smiling. */
    @Test
    fun weakEyeClosingWhileSmilingIsGraded() {
        val engine = FaceEngine(FaceLibrary.smile)
        smileFrames(0.3, 0.6, 0.25, 0.0).forEach { engine.process(it) }
        val rep = assertNotNull(engine.reps.firstOrNull())
        val synkinesis = assertNotNull(rep.synkinesis)
        assertEquals(BodySide.LEFT, rep.weaker)
        assertEquals(FaceRegion.EYE, synkinesis.region)
        assertTrue(abs(synkinesis.left - 0.25) < 0.02)
        assertEquals(BodySide.LEFT, synkinesis.side)
        assertEquals(2, synkinesis.grade)
        assertNull(rep.eyeClosure)
    }

    /** A fresh palsy: the healthy side's eye narrows with its own strong smile. That's normal. */
    @Test
    fun healthyEyeNarrowingWithItsSmileIsNotSynkinesis() {
        val engine = FaceEngine(FaceLibrary.smile)
        smileFrames(0.1, 0.7, 0.0, 0.3).forEach { engine.process(it) }
        val synkinesis = assertNotNull(engine.reps.firstOrNull()?.synkinesis)
        assertEquals(0, synkinesis.grade)
        assertNull(synkinesis.side)
    }

    @Test
    fun aBlinkDuringTheSmileDoesNotCount() {
        val engine = FaceEngine(FaceLibrary.smile)
        smileFrames(0.6, 0.6, 0.0, 0.0, blinkAt = 5).forEach { engine.process(it) }
        assertEquals(0, assertNotNull(engine.reps.firstOrNull()?.synkinesis).grade)
    }

    /** Guided eye closure: the left eye closes 60%, the right all the way, and the left mouth corner pulls up. */
    @Test
    fun eyeClosureMeasuresEachEyeAndTheMouth() {
        val engine = FaceEngine(FaceLibrary.eyeClosure)
        engine.guide = FaceGuide(move = 1.0, relax = 0.5)
        val frames = (0 until 20).map {
            lidFace(it / 30.0, mapOf("eyeBlinkLeft" to 0.05, "eyeBlinkRight" to 0.05))
        }.toMutableList()
        for (i in 0 until 36) {
            val k = min(1.0, i / 6.0)
            frames += lidFace(
                20.0 / 30 + i / 30.0,
                mapOf("eyeBlinkLeft" to 0.05 + 0.5 * k, "eyeBlinkRight" to 0.05 + 0.9 * k),
                closeLeft = 0.6 * k, closeRight = k, cornerUpLeft = 8 * k,
            )
        }
        frames.forEach { engine.process(it) }
        val rep = assertNotNull(engine.reps.firstOrNull())
        val closure = assertNotNull(rep.eyeClosure)
        assertTrue(abs(closure.left - 60) < 2)
        assertTrue(closure.right > 98)
        assertEquals(BodySide.LEFT, closure.incomplete)
        val synkinesis = assertNotNull(rep.synkinesis)
        assertEquals(FaceRegion.MOUTH, synkinesis.region)
        assertTrue(abs(synkinesis.left - 0.04) < 0.003)
        assertEquals(BodySide.LEFT, synkinesis.side)
        assertEquals(2, synkinesis.grade)
    }

    @Test
    fun summaryTakesTheMedianAndLeavesAssistedOut() {
        fun rep(grade: Int, left: Double, assisted: Boolean = false) = FaceRep(
            0.3, 0.6, 50.0, BodySide.LEFT, 1.0, assisted,
            synkinesis = FaceSynkinesis(FaceRegion.EYE, left, 0.0, if (grade > 0) BodySide.LEFT else null, grade),
        )
        val summary = assertNotNull(FaceSynkinesis.summary(listOf(rep(0, 0.05), rep(2, 0.25), rep(3, 0.4), rep(3, 0.5, assisted = true))))
        assertEquals(2, summary.grade)
        assertEquals(BodySide.LEFT, summary.side)
        assertTrue(abs(summary.left - 0.25) < 0.001)
        assertNull(FaceSynkinesis.summary(listOf(rep(1, 0.1, assisted = true))))

        fun eyes(left: Double, right: Double) = FaceRep(0.0, 0.0, 0.0, null, 1.0, eyeClosure = FaceEyeClosure(left, right))
        val closure = assertNotNull(FaceEyeClosure.summary(listOf(eyes(70.0, 95.0), eyes(90.0, 96.0), eyes(72.0, 94.0))))
        assertEquals(72.0, closure.left)
        assertEquals(BodySide.LEFT, closure.incomplete)
    }

    @Test
    fun withoutEyeLidsThereIsNothingToRead() {
        val engine = FaceEngine(FaceLibrary.smile)
        val lids = setOf(FaceLandmark.LEFT_EYE_TOP, FaceLandmark.LEFT_EYE_BOTTOM, FaceLandmark.RIGHT_EYE_TOP, FaceLandmark.RIGHT_EYE_BOTTOM)
        smileFrames(0.6, 0.6, 0.0, 0.0).map { it.copy(points = it.points - lids) }.forEach { engine.process(it) }
        assertNull(assertNotNull(engine.reps.firstOrNull()).synkinesis)
    }
}
