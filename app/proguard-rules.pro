-keep class com.logosforgestudios.romodel.nativebridge.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
-keep class com.logosforgestudios.romodel.engine.scene.** { *; }
-keep class com.logosforgestudios.romodel.engine.math.** { *; }
-keep class com.google.android.filament.** { *; }
-dontwarn com.google.android.filament.**
-dontwarn kotlin.annotations.jvm.**
