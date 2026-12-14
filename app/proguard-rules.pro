# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Preserve kotlinx.serialization @Serializable models and serializers
-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.data.**$$serializer { *; }
-keepclassmembers class com.example.data.** {
    *** Companion;
}

# Room Database generated implementations & entities
-keep class * extends androidx.room.RoomDatabase
-keep class com.example.data.local.** { *; }
-dontwarn androidx.room.paging.**

# MediaPipe (scoped to Hand Landmarker) & LiteRT native JNI hooks
-keep class com.google.mediapipe.framework.** { *; }
-keep class com.google.mediapipe.tasks.core.** { *; }
-keep class com.google.mediapipe.tasks.vision.core.** { *; }
-keep class com.google.mediapipe.tasks.vision.handlandmarker.** { *; }
-keep class com.google.protobuf.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-dontwarn com.google.mediapipe.**
-dontwarn com.google.ai.edge.litert.**

# CameraX reflection & config
-keep class androidx.camera.** { *; }
-keepclassmembers class * implements androidx.camera.core.impl.Config$Option { *; }

# Strip debug/verbose logs in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
}
