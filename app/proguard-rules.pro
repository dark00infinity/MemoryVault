# GGUF native inference engine (libs/gguf_lib-release.aar) — JNI callbacks look
# up GGMLEngine/GenerationEvent by name, so R8 must never rename or strip them.
-keep class com.dark.gguf_lib.** { *; }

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
