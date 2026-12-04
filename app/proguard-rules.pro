# Keep line numbers for debugging stack traces
-keepattributes SourceFile,LineNumberTable

# CameraX keep rules
-keep class androidx.camera.** { *; }
-keep interface androidx.camera.** { *; }

# Datastore & Coroutines keep rules
-keep class androidx.datastore.** { *; }
-keep class kotlinx.coroutines.** { *; }

# Compose keep rules
-keep class androidx.compose.** { *; }

# ML Kit Selfie Segmentation keep rules
-keep class com.google.mlkit.** { *; }
-keep interface com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**


