# ONNX Runtime
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Vosk & JNA native JNI bindings
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-dontwarn com.sun.jna.**
-dontwarn org.vosk.**
-dontwarn java.awt.**
-dontwarn javax.naming.**
-dontwarn org.slf4j.**

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**

# Glide
-keep public class * implements com.bumptech.glide.module.GlideModule
-keep class * extends com.bumptech.glide.module.AppGlideModule { <init>(...); }

# WorkManager Workers
-keep class com.aichat.local.worker.** { *; }

# Keep Android UI custom views referenced in XML
-keep class com.aichat.local.ui.ImageEditView { *; }
-keep class com.aichat.local.ui.ZoomImageView { *; }
-keep class com.aichat.local.ui.PadChartView { *; }
-keep class com.aichat.local.ui.ColorPaletteView { *; }
