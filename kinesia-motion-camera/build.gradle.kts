import java.net.URI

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
        noCompress += "task"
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
tasks.named("preBuild") { dependsOn(downloadPoseModel, downloadFaceModel, downloadHandModel) }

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
