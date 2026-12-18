import java.net.URI
import java.util.zip.ZipInputStream

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    `maven-publish`
}

android {
    namespace = "one.kinesia.motion.camera"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The .task model is already compressed; keep it as is so MediaPipe can map it.
    androidResources {
        noCompress += listOf("task", "onnx")
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

kotlin {
    jvmToolchain(17)
    explicitApi()
}

dependencies {
    api(project(":kinesia-motion"))
    api(libs.camera.camera2)
    api(libs.camera.lifecycle)
    implementation(libs.androidx.core)
    implementation(libs.mediapipe.tasks.vision)
    // RTMPose, for the big and small toe (ankle inversion and eversion).
    implementation(libs.onnxruntime.android)
}

// MediaPipe's pose model ships inside the AAR, so apps don't have to bundle it themselves.
// Downloaded once into src/main/assets (git-ignored), then reused.
val downloadPoseModel by tasks.registering {
    val model = "pose_landmarker_lite.task"
    val url = "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/latest/$model"
    val target = layout.projectDirectory.file("src/main/assets/$model")
    outputs.file(target)
    doLast {
        val file = target.asFile
        if (file.exists()) return@doLast
        file.parentFile.mkdirs()
        URI(url).toURL().openStream().use { input -> file.outputStream().use { input.copyTo(it) } }
    }
}
// The face model, for facial physio (Bell's palsy): 478 mesh points and 52 blendshapes per frame.
val downloadFaceModel by tasks.registering {
    val model = "face_landmarker.task"
    val url = "https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/latest/$model"
    val target = layout.projectDirectory.file("src/main/assets/$model")
    outputs.file(target)
    doLast {
        val file = target.asFile
        if (file.exists()) return@doLast
        file.parentFile.mkdirs()
        URI(url).toURL().openStream().use { input -> file.outputStream().use { input.copyTo(it) } }
    }
}
// The hand model, to notice a hand over the face (the patient helping the weak side): those reps aren't measured.
val downloadHandModel by tasks.registering {
    val model = "hand_landmarker.task"
    val url = "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/latest/$model"
    val target = layout.projectDirectory.file("src/main/assets/$model")
    outputs.file(target)
    doLast {
        val file = target.asFile
        if (file.exists()) return@doLast
        file.parentFile.mkdirs()
        URI(url).toURL().openStream().use { input -> file.outputStream().use { input.copyTo(it) } }
    }
}
// RTMPose-s with Halpe's 26 points (MMPose, OpenMMLab): the big and small toe, for ankle inversion and
// eversion. Comes zipped with MMDeploy's files; only end2end.onnx is kept.
val downloadFootModel by tasks.registering {
    val model = "rtmpose_s_halpe26.onnx"
    val url = "https://download.openmmlab.com/mmpose/v1/projects/rtmposev1/onnx_sdk/" +
        "rtmpose-s_simcc-body7_pt-body7-halpe26_700e-256x192-7f134165_20230605.zip"
    val target = layout.projectDirectory.file("src/main/assets/$model")
    outputs.file(target)
    doLast {
        val file = target.asFile
        if (file.exists()) return@doLast
        file.parentFile.mkdirs()
        ZipInputStream(URI(url).toURL().openStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: error("end2end.onnx is not in $url")
                if (entry.name.endsWith("end2end.onnx")) {
                    file.outputStream().use { zip.copyTo(it) }
                    break
                }
            }
        }
    }
}
tasks.named("preBuild") { dependsOn(downloadPoseModel, downloadFaceModel, downloadHandModel, downloadFootModel) }

afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                artifactId = "kinesia-motion-camera"
                from(components["release"])
            }
        }
    }
}
