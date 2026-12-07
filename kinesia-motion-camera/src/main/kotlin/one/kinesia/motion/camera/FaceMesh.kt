//
//  FaceMesh.kt
//  KinesiaMotion (Android) · kinesia-motion-camera
//
//  Created by Deiby Mejia Ruiz on 7/12/26.
//
//  MediaPipe's face mesh connections, for drawing a mask over FaceFrame.mesh. Same lists as
//  FaceMesh.swift on iOS, so the mask looks the same on both.
//

package one.kinesia.motion.camera

import com.google.mediapipe.tasks.components.containers.Connection
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker

/** Pairs of mesh indices to join with a line. */
public object FaceMesh {
    /** Triangles over the whole face (the "scanned" look). */
    public val tesselation: List<Pair<Int, Int>> = pairs(FaceLandmarker.FACE_LANDMARKS_TESSELATION)
    public val faceOval: List<Pair<Int, Int>> = pairs(FaceLandmarker.FACE_LANDMARKS_FACE_OVAL)
    public val lips: List<Pair<Int, Int>> = pairs(FaceLandmarker.FACE_LANDMARKS_LIPS)
    public val eyes: List<Pair<Int, Int>> = pairs(FaceLandmarker.FACE_LANDMARKS_LEFT_EYE) + pairs(FaceLandmarker.FACE_LANDMARKS_RIGHT_EYE)
    public val eyebrows: List<Pair<Int, Int>> = pairs(FaceLandmarker.FACE_LANDMARKS_LEFT_EYE_BROW) + pairs(FaceLandmarker.FACE_LANDMARKS_RIGHT_EYE_BROW)
    public val irises: List<Pair<Int, Int>> = pairs(FaceLandmarker.FACE_LANDMARKS_LEFT_IRIS) + pairs(FaceLandmarker.FACE_LANDMARKS_RIGHT_IRIS)

    private fun pairs(connections: Set<Connection>): List<Pair<Int, Int>> = connections.map { it.start() to it.end() }
}
