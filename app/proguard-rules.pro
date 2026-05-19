# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in the Android SDK ProGuard configuration.

# MediaPipe LLM Inference - keep native method bindings
-keep class com.google.mediapipe.** { *; }
-dontwarn com.google.mediapipe.**

# Coroutines
-dontwarn kotlinx.coroutines.**
