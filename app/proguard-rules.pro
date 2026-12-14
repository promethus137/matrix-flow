# Rules for when minification (R8) is switched on for release (audit L7).
# Minification is currently off (app/build.gradle.kts), so these are ready for when it's enabled.

# Nothing Glyph Matrix SDK: its classes talk to the system Glyph service over AIDL; keep them whole.
-keep class com.nothing.ketchum.** { *; }
-keep class com.nothing.thirdparty.** { *; }

# Glyph Toy and notification-listener services are referenced by name from the manifest
# (kept by AGP automatically), but their message constants are read via the SDK: keep members.
-keep class com.matrixstudio.toys.** { *; }
-keep class com.matrixstudio.notify.** { *; }

# Old-WebView fallback bridge in the in-app Glyph Museum: methods are called from JavaScript by name.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
