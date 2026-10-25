# Changelog

## 0.1.0 · 2026-10-25

First release: the Kotlin port of KinesiaMotion for iOS 0.3.0.

### kinesia-motion (pure Kotlin)
- `Pose`, `Joint`, `BodySide`, `Measure`, `LandmarkRef`: the same angles as iOS.
- `ExerciseDefinition`, `FormRule` and `ExerciseLibrary` with the same eight exercises, ids and thresholds.
  The exercise JSON is the same format the iOS SDK reads and writes.
- `RepEngine` with reps, holds, form checking and per-rep metrics.
- `MotionSession` with `snapshot` (`StateFlow`), `events` (`SharedFlow`), visibility, setup check and baseline.
- `PoseProvider` as a `Flow`, and `RecordedPoseProvider`.
- `BlazePose`: MediaPipe's 33 landmarks as a `Pose` (neck and root are midpoints).
- The JVM tests reproduce the iOS tests.

### kinesia-motion-camera (Android, minSdk 24)
- `CameraPoseProvider`: CameraX and MediaPipe Pose Landmarker. The front camera is mirrored like the preview, with the sides un-mirrored.
- `VideoPoseProvider`: poses from a video file with the same model.
- The model (`pose_landmarker_lite.task`) ships inside the AAR.

### Notes
- The camera module has not been tested on a device yet.
