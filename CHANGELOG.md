# Changelog

## 0.19.0 · 2026-12-20

Synkinesis and eye closure in the face module, from the points the face detector already gives.

- `FaceRep.synkinesis` (`FaceSynkinesis`): while a movement is near its peak, how much the part of the face
  it shouldn't move did, per side: the eye closing during the nose and mouth movements, the mouth corner
  moving during the brow and eye movements (`FaceMovement.watches`, `FaceRegion`). Graded 0–3 (none, mild,
  moderate, severe) like the Sunnybrook synkinesis score, only on the side that didn't move more in the
  movement itself, so a healthy eye narrowing with its own strong smile isn't counted. Blinks are left out.
- `FaceRep.eyeClosure` (`FaceEyeClosure`), eye closure only: how far each eye closed (0–100% of its rest
  opening) and `incomplete`, the eye that closed 15 points less than the other.
- `FaceSynkinesis.summary(reps)` and `FaceEyeClosure.summary(reps)`: one value per movement (medians, assisted
  reps left out).
- Cutoffs are provisional, not yet checked with a physio. Both are null when the frames lack the eye lids.

## 0.18.0 · 2026-12-20

The Timed Up and Go test (CDC STEADI), seen from the side like the chair stand test.

- `TimedUpAndGoTest`: once the patient sits still it is ready; `start` on "go" starts the clock; the test
  finishes by itself when the patient sits down again after being up at least 2 s (out of view in between
  is fine), or after 120 s. `stop` ends it by hand. Events: ready, stood up (seconds after "go"), finished.
- `TimedUpAndGoResult`: total seconds, time to stand, time to sit at the end, whether it was stopped by hand
  or hit the limit, and the share of frames with the leg in view. `atFallRisk` = 12 s or more
  (`TimedUpAndGoNorms`).
- `WalkingAid` (none, cane, walker), noted with each result.
- The chair stand test and the TUG share how they read the thigh; the chair stand test behaves the same.

## 0.17.0 · 2026-12-19

The best repetition as body points, to play it back on a 3D avatar.

- `RepMotion`: one repetition frame by frame: 18 joints (`RepMotion.JOINTS`) with x, y, z, the time
  and the measured value of each frame. `Space.WORLD` keeps the 3D points (meters, y up); `Space.IMAGE`, when the
  phone gave no 3D for most frames, keeps the image points in image heights with y up. `encoded()` and
  `RepMotion.decode` write and read compact JSON (about 10–40 KB) that the iOS SDK reads and writes the same way.
- `MotionSession.bestMotion`: the clean rep with the highest peak, cut from rest to rest from the
  last 15 seconds of poses, at up to 30 frames per second. `recordsMotion = false` keeps nothing.
  `reset()` and `configure` clear it.
- No video and no face points are kept.

## 0.16.0 · 2026-12-17

Ankle inversion and eversion, lying down, read from the feet with RTMPose.

- `Joint` gains `LEFT_BIG_TOE`, `RIGHT_BIG_TOE`, `LEFT_SMALL_TOE` and `RIGHT_SMALL_TOE`; `LandmarkRef` gains
  `"bigToe"` and `"smallToe"`. Neither MediaPipe nor Apple Vision gives them: they come from RTMPose-s
  (MMPose, Halpe's 26 points). A `when` over every `Joint` needs the new cases.
- `RTMPoseFoot`: the crop of the legs (`legBox`, `Crop`, MMPose's 1.25 padding at 192 × 256), the
  decoding of its SimCC output and `adding(keypoints, crop, pose, mirrored)`, which puts the toes into a pose.
  `kinesia-motion-camera` runs it with ONNX Runtime 1.32.0: `CameraPoseProvider(feet = true)`. The
  model downloads at build time, like MediaPipe's.
- `Measure.Lift`: the signed angle of a segment against a reference line, positive when its end
  rises in the image. Stays the same when the phone is rolled.
- `ExerciseLibrary.ankleInversionLying` and `ankleEversionLying`: the forefoot (small toe → big toe)
  against the line of the knees, with the phone at the feet. 0° = forefoot level with the knees.
  Targets (35° and 15°) are provisional. `ExerciseDefinition.needsFootDetector` says which exercises need RTMPose.
- Not validated against a goniometer yet.

## 0.15.0 · 2026-12-16

Ankle lying down: dorsiflexion and plantarflexion the way they're taken with a goniometer.

- `Joint` gains `LEFT_HEEL`, `RIGHT_HEEL`, `LEFT_TOE` and `RIGHT_TOE`; `LandmarkRef` gains `"heel"`
  and `"toe"`. A `when` over every `Joint` needs the new cases.
- `Measure.Closing` and `Measure.Opening`: how far two segments are from a right angle, each way.
- `ExerciseLibrary.ankleDorsiflexionLying` and `anklePlantarflexionLying`: the sole against the
  shin, 0° = foot square to the shin. Only the shin and foot have to be in view.
- Not validated against a goniometer yet.
- Same as KinesiaMotion (iOS) 0.15.0.

## 0.14.0 · 2026-12-11

Scored movement tests (movement screen): squat, single-leg squat and lunge, scored 0–100.

- `MovementTest(kind, side)`: learns the standing posture, counts `targetReps` reps (5 by default)
  and keeps each rep's worst moment: depth, knee toward the midline (frontal plane projection
  angle), pelvic drop and trunk lean. The squats are seen from the front; the lunge from the side.
- `MovementScoring`: each part scores 100 at its "full" mark and 0 at its "zero" mark, linear
  between; the total weighs depth 30%, alignment 30%, pelvis 20% and trunk 20% (re-weighted over
  the parts the view can see). `overall` averages the tests (each single-leg test as the mean of
  both legs) and `sideGap` gives the points between legs.
- The marks are provisional until validated with a physio.
- Same as KinesiaMotion (iOS) 0.14.0.

## 0.13.0 · 2026-12-11

Side to train in the facial rehab exercises. Reps counted by the side that moved more, so the
healthy side moving alone counted a rep for a patient training the weak one.

- `FaceEngine.countedSide` (`BodySide?`): with thresholds, a rep starts, ends and counts by that
  side's movement. `null` (the default) counts by either side, as before.
- Symmetry and `weaker` are still worked out from both sides.
- Guided attempts (`guide`) ignore it: the symmetry test measures both sides.
- Same as KinesiaMotion (iOS) 0.13.0.

## 0.12.0 · 2026-12-11

Guided attempts for the facial symmetry test. Counting by thresholds dropped the very movements a
test is for: a weak side that barely moves, or not at all, never "counted".

- `FaceEngine.guide` (`FaceGuide`, move 4 s, relax 3 s by default): attempts follow the clock
  instead of `movement.low` / `movement.high`. `AttemptStarted` says when to move; each attempt
  ends with `RepCompleted` and keeps each side's largest change from rest, 0 and below included.
- `FaceRep.isStill`: neither side passed `movement.low`. No symmetry to tell (0, no weaker side),
  left out of `averageSymmetry`. A weak side that stays still while the other moves is 0%.
- An attempt with fewer than `minimumFrames` frames facing the camera is done again.
- Without a guide nothing changes: exercises still count by thresholds.
- Same as KinesiaMotion (iOS) 0.12.0.

## 0.11.0 · 2026-12-11

Fixes from a test on a phone (9/12/26), where reps were wrongly rejected or counted:

- Form rules skip frames where the detector isn't sure of the rule's joints (below
  `RepEngine.clearConfidence`). A fast arm blurs the wrist, and a wrist guessed in the wrong place
  read as a bent elbow, so shoulder flexion with a straight arm never counted.
- Shoulder flexion, abduction and extension take up to 35° of elbow bend as a straight arm
  (was 25°).
- `Rep.viewIssue`: a rep done standing the wrong way for most of it (`TURN_SIDEWAYS` in a
  side-view exercise, `FACE_CAMERA` in a front-view one) is rejected, since the angle can't be read
  like that. Waving the hand at the camera while facing it counted elbow flexion reps.
  `RepEngine.viewIssue` is what the patient is doing now (`MotionSession` sets it from its
  setup check); `RepEngine.wrongViewTolerance` (0.5) is the share of a rep allowed that way.
- `SetupCheck` judges distance and edges (`MOVE_CLOSER`, `STEP_BACK`) on the measured limb only,
  not on a form rule's joints: hips at the bottom edge asked to "step back" with the arm in view.
- Same as KinesiaMotion (iOS) 0.11.0.

## 0.10.0 · 2026-12-09

The 30-second chair stand test (CDC STEADI), so the apps can run it with the camera:

- `ChairStandTest`: counts full stands from a chair in 30 s, side view. Reads the thigh from
  vertical (seated ≥ 60°, standing ≤ 25°) and the knee (≤ 30° flexion to call it standing), so a
  half stand doesn't count. Ready once the patient sits still for 0.5 s; `start(time)` after the
  app's countdown; finishes by itself or with `stop(time)`. More than halfway up when time runs out
  counts (CDC rule). Picks the leg the detector sees better each frame.
- `ChairStandResult`: stands, when each one happened, whether the last was a half stand, duration
  and the share of frames where the leg was seen.
- `ChairStandNorms` and `ReferenceSex`: CDC "below average" cutoffs by age (60–94) and sex.
- Same thresholds and rules as KinesiaMotion (iOS) 0.10.0.

## 0.9.0 · 2026-12-07

The whole face mesh, for drawing a mask like iOS does:

- `FaceFrame.mesh`: every point (0..477) as the detector saw it, never side-swapped. Empty from
  providers that don't give it; `FaceEngine` ignores it.
- `FaceFrame.imageSize`: size of the image the points are in, so a mask lands on the preview.
- `FaceMesh` (kinesia-motion-camera): MediaPipe's connections (tesselation, face oval, eyes,
  eyebrows, lips, irises) as pairs of indices.

## 0.8.0 · 2026-12-06

The rest of a Bell's palsy home exercise sheet (physio's sheet, 5/12/26), so the app can run it whole. Same as KinesiaMotion for iOS 0.9.0:

- New movements, read from MediaPipe's per-side expression coefficients: `browDown` (frown),
  `upperLipRaise`, `closedSmile` (smile with the lips closed), `lowerLipDown` (show the lower teeth),
  `pout` (mouth corners down) and `lipPress`.
- Thresholds are provisional: set above the resting noise of a patient video (99th percentile
  0.02–0.08 for these coefficients), not yet checked against a healthy face doing each one.
- `FaceLibrary.all` now lists the 11 movements in session order, top of the face to the bottom.
- Not added, because the face model can't measure them: flaring the nostrils (below the point noise),
  blowing (`cheekPuff` stays at 0) and tensing the neck (no neck points).

## 0.7.0 · 2026-12-06

- `CameraFaceProvider` now fills `FaceFrame.isHandOverFace`: MediaPipe's Hand Landmarker runs on one
  frame in three, and a hand with at least 3 of its 21 points inside the face's box counts as over the
  face (same rule as the iOS app). The hand model (`hand_landmarker.task`, about 7.8 MB) ships in the
  AAR like the pose and face models. Pass `handModelAssetPath = null` to skip the check; a model that
  fails to load also leaves it false.

## 0.6.0 · 2026-12-06

Fixes from a recording of a patient with a left Bell's palsy doing the five movements (5/12/26). Same API and thresholds as KinesiaMotion for iOS 0.8.0.

- `lipPucker` now reads each mouth corner's distance to the face's midline (new signal
  `TowardMidline`), not to the lip center. Puckering, the healthy corner moves in and pushes the lips
  across, so the weak corner moves out; against the lip center the weak side looked stronger
  (37% "right side weaker" for a left palsy). Against the midline the same reps read left weaker.
- `noseWrinkle` now reads the nostril's height under the eye line (new signal `TowardEyeLine`), which
  squinting doesn't move, with thresholds raised to 0.02 / 0.04 eye spans. The old 0.012 sat at about
  twice the point noise, so noise counted as reps (78–94% for a nose that barely moved).
- `FaceFrame.isHandOverFace`, `FaceRep.assisted` and `FaceEvent.HandOverFaceChanged`: a rep done
  with a hand over the face (the patient helping the weak side, as the physio's sheet asks) counts but
  is marked assisted and left out of `averageSymmetry`. Providers that can't tell leave it false.
- `Face.axes(frame)`: the face's own axes (midline and eye line, in eye spans) for point measures.
- Movement ids don't change; saved sessions keep their meaning.

## 0.5.0 · 2026-12-05

Facial movements, for facial physio (Bell's palsy). Same API and thresholds as KinesiaMotion for iOS 0.7.0.

- `FaceFrame`: one frame of a face (MediaPipe Face Mesh points by index, ARKit/MediaPipe blendshapes),
  sides as the patient's. `swappingSides()` for detectors that see a mirror image.
- `FaceProvider`: a stream of face frames, like `PoseProvider` for the body.
- `FaceLibrary`: the five Sunnybrook movements (`browRaise`, `eyeClosure`, `smile`, `noseWrinkle`,
  `lipPucker`). Brows, eyes and smile read blendshapes; nose and lips read point distances, because
  MediaPipe's `noseSneer` stays near 0.
- `FaceEngine`: learns the patient's rest, measures each side as a change from it, counts each movement
  and reports a `FaceRep` with both peaks, the symmetry (weaker ÷ stronger) and the weaker side. Frames
  with the head turned or tilted are skipped (`headTurnChanged`): turning faked asymmetry on video.
- kinesia-motion-camera: `CameraFaceProvider`, live face frames from the camera with MediaPipe's
  Face Landmarker (model downloaded at build time, like the pose model).
- Checked on a device recording: normal smiles 96–100%, one-sided smiles 35–53%, brows 97%.

## 0.4.1 · 2026-12-05

Fix: a rep seen on only a few frames counted, even with the elbow raised. Same rules as KinesiaMotion for iOS 0.6.1.

- A rep now counts only when the joints were in view for it: at least `minimumFramesPerRep` frames (5),
  no stretch longer than `maximumGap` (0.5 s) without them, and at least `minimumClearShare` (30%) of its
  frames seen clearly (weakest joint confidence ≥ `clearConfidence`, 0.5). Otherwise it is rejected
  with `Rep.lostTracking` set and no faults, so the app can say it couldn't see the patient.
- Seen on device: elbow flexion in side view with the arm overhead. Vision lost the shoulder and elbow
  on most frames and a 3-frame rep counted; the raised elbow was hidden in the gaps.

## 0.4.0 · 2026-11-12

Four new exercises, twelve in all. Same ids and thresholds as KinesiaMotion for iOS 0.6.0.

- `shoulderExtension` (`shoulder.extension`): straight arm back, side view. Target 50°.
- `hipExtensionStanding` (`hip.extension.standing`): straight leg back, side view. Target 20°.
- `trunkFlexion` (`trunk.flexion`): forward bend, side view, region `BACK`. Reads the trunk's lean
  from vertical (shoulder over hip), which adds lumbar and hip flexion. Target 70°.
- `trunkLateralFlexion` (`trunk.lateralFlexion`): side bend, front view, region `BACK`. Reads the
  midline (neck to root) against vertical; run once per side. Target 30°.
- Extensions read the same angle as the matching flexion, which has no direction: the app tells the
  patient which way to move.

## 0.3.0 · 2026-11-06

Choose 2D or 3D. Same API as KinesiaMotion for iOS 0.5.0.

- `MotionSession(space = …)` and `MotionSession.space`: `IMAGE` always measures in 2D, `WORLD` always in 3D
  (needs a provider with `world = true`), null (default) uses 3D whenever the pose has it. It can change live.
- `RepEngine.space` does the same without a session; form rules follow it too.

## 0.2.0 · 2026-11-06

3D measurement, opt-in. Same API as KinesiaMotion for iOS 0.4.0.

- `Pose.world`: optional 3D positions (`Point3`, meters, y up) for the joints in `points`. `pose.imageOnly` drops them.
- `Measure.value(pose, side)` measures in 3D when every joint it needs has a world point, and on the
  image otherwise. `imageValue`, `worldValue` and `value(pose, side, space)` with `MeasureSpace` force one space.
- `BlazePose.pose(worldLandmarks = …)` takes MediaPipe's world landmarks and turns them to y up.
- `CameraPoseProvider(world = true)` and `VideoPoseProvider(world = true)` read MediaPipe's world landmarks.
  Off by default, so nothing changes for existing apps.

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
