# KinesiaMotion para Android

El SDK de Kinesia en Kotlin: mide ángulos articulares y cuenta repeticiones con la cámara.
Es el equivalente de [KinesiaMotion para iOS](https://github.com/elmaedesistemas/kinesia-motion-ios), con los
mismos ángulos, el mismo conteo y el mismo catálogo de ejercicios. El JSON de ejercicios se comparte entre
las dos plataformas.

| Módulo | Qué tiene | Depende de |
| --- | --- | --- |
| `kinesia-motion` | `Pose`, `Measure`, `ExerciseLibrary`, `RepEngine`, `MotionSession`, `SetupCheck`, `RecordedPoseProvider`, `BlazePose` | Solo Kotlin (JVM), coroutines y kotlinx.serialization |
| `kinesia-motion-camera` | `CameraPoseProvider` (CameraX) y `VideoPoseProvider`, los dos con MediaPipe Pose Landmarker | Android, `minSdk 24` |

## Instalación (JitPack)

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}

// build.gradle.kts de la app
dependencies {
    implementation("com.github.elmaedesistemas.kinesia-motion-android:kinesia-motion-camera:0.1.0")
    // Solo el núcleo, sin cámara (por ejemplo, en un servidor o en pruebas):
    // implementation("com.github.elmaedesistemas.kinesia-motion-android:kinesia-motion:0.1.0")
}
```

Los tags no llevan `v`, igual que en iOS: `0.1.0`, `0.2.0`…

## Uso

```kotlin
val camera = CameraPoseProvider(
    context = this,
    lifecycleOwner = this,
    camera = CameraPoseProvider.Camera.FRONT,
    previewSurface = previewView.surfaceProvider,
)
val session = MotionSession(ExerciseLibrary.elbowFlexion, BodySide.RIGHT)

session.start(camera, lifecycleScope)

lifecycleScope.launch {
    session.snapshot.collect { snapshot ->
        angleText.text = snapshot.value?.let { "${it.roundToInt()}°" } ?: "–"
        repsText.text = "${snapshot.repCount}"
    }
}
lifecycleScope.launch {
    session.events.collect { event ->
        when (event) {
            is MotionEvent.RepCompleted -> speak("¡Bien!")
            is MotionEvent.FormFault -> speak(texto(event.feedback)) // event.feedback.rawValue = "keepUpperArmStill"
            is MotionEvent.SetupChanged -> mostrarAvisos(event.issues)
            else -> {}
        }
    }
}
```

- `session.stop()` apaga la cámara. Cuando termina el scope, también se apaga.
- La app pide el permiso `CAMERA` antes de llamar a `start`. Con `CameraPoseProvider.isAuthorized(context)` se revisa si ya lo tiene.
- Para la primera medición: `startBaseline(reps = 3)`, y luego `snapshot.baseline?.result`.
- `session.process(pose)` alimenta la sesión a mano, con poses que vengan de cualquier fuente.

### Ejercicios en JSON

```kotlin
val ejercicios = ExerciseLibrary.decode(json)   // el mismo formato que lee iOS
val texto = ExerciseLibrary.encode(ExerciseLibrary.all)
```

### Video

```kotlin
val poses = VideoPoseProvider(context, uri, framesPerSecond = 24.0).readAll()
```

## Diferencias con iOS

La API es la misma, con estos cambios para que se sienta natural en Kotlin:

| iOS (Swift) | Android (Kotlin) |
| --- | --- |
| `AsyncStream<Pose>` | `Flow<Pose>` |
| `session.snapshot` con `@Observable` | `session.snapshot: StateFlow<MotionSnapshot>` |
| `session.events()` | `session.events: SharedFlow<MotionEvent>` |
| `session.start(with:)` | `session.start(provider, scope)` |
| `.leftShoulder`, `.keepUpperArmStill` | `Joint.LEFT_SHOULDER`, `FormFeedback.KEEP_UPPER_ARM_STILL` (`rawValue` da el nombre de iOS) |
| `"shoulder"` como literal | `LandmarkRef.of("shoulder")` o `Measure.Flexion("shoulder", "elbow", "wrist")` |
| `VisionPoseProvider` (Apple Vision) | `CameraPoseProvider` (MediaPipe) |
| `CGPoint`, `TimeInterval` | `Point`, `Double` en segundos |

### Detector

Apple Vision da 19 puntos y MediaPipe da 33 (BlazePose). `BlazePose.pose(...)` convierte los 33 puntos a los
19 `Joint` del SDK. El cuello y la raíz (`NECK` y `ROOT`) no existen en BlazePose, así que se calculan como el
punto medio de los hombros y de las caderas. Como la conversión es Kotlin puro, se prueba en la JVM. MediaPipe
es el mismo modelo que usará el SDK web.

## Desarrollo

```bash
./gradlew :kinesia-motion:test
```

Las pruebas del núcleo corren en la JVM, sin emulador. Reproducen las de Swift, más las de `BlazePose`.

La primera vez que se compila `kinesia-motion-camera`, la tarea `downloadPoseModel` descarga
`pose_landmarker_lite.task` (unos 5 MB) en `kinesia-motion-camera/src/main/assets/`. Ese archivo está en
`.gitignore` y viaja dentro del AAR.

## Por verificar en un teléfono

El módulo de cámara todavía no se ha probado en un dispositivo:

- **Lados con la cámara frontal:** levantar el brazo izquierdo debe dar `LEFT_*`. El cuadro se espeja y los lados se invierten, igual que en iOS.
- **Videos:** confirmar que `VideoPoseProvider` lee bien los videos grabados en vertical, porque `MediaMetadataRetriever` aplica la rotación según el dispositivo.
- **Precisión:** como en iOS, falta validar la precisión contra un goniómetro (±5°) en el piloto.
