# On-device language model runtimes. Their native code finds Java classes and methods by
# name (JNI callbacks), so R8 must never rename or strip them.
-keep class com.google.ai.edge.litertlm.** { *; }
-keep class com.arm.aichat.** { *; }
# LiteRT-LM reads and writes messages as JSON with Gson, by reflection.
-keepattributes Signature
-keep class com.google.gson.** { *; }

# Keep Room generated code
-keep class * extends androidx.room.RoomDatabase { *; }

# MediaPipe text embedder
-keep class com.google.mediapipe.** { *; }
# Graph/profiling classes in the MediaPipe framework that the text embedder never uses
-dontwarn com.google.auto.value.extension.memoized.Memoized
-dontwarn com.google.mediapipe.proto.CalculatorProfileProto$CalculatorProfile
-dontwarn com.google.mediapipe.proto.GraphTemplateProto$CalculatorGraphTemplate

# ML Kit
-keep class com.google.mlkit.** { *; }

# Kotlin serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# MediaPipe 1.1 can run LiteRT-LM embedding models, which need a newer LiteRT-LM than the language
# model runtime uses. The app's embedding model is a plain .task file and never takes that path.
-dontwarn com.google.ai.edge.litertlm.EmbeddingEngine
-dontwarn com.google.ai.edge.litertlm.EmbeddingEngineConfig
-dontwarn com.google.ai.edge.litertlm.EmbeddingOptions
-dontwarn com.google.ai.edge.litertlm.EmbeddingResponse
