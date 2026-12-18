# MediaPipe loads its native graph by reflection.
-keep class com.google.mediapipe.** { *; }
-dontwarn com.google.mediapipe.**

# ONNX Runtime (RTMPose for the toes) reaches its Java classes from native code.
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**
