# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html


# Uncomment this to preserve the line number information for
# debugging stack traces.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Disable shrinking, optimization, and obfuscation for app code.
-keep class xtr.keymapper.**  { *; }
-keep class xtr.keymapper.**$* { *; }
-keep class com.genymobile.scrcpy.** { *; }
-keep class com.genymobile.scrcpy.**$* { *; }

# Keep Android framework / hidden API references untouched and suppress missing-class
# errors for compileOnly hidden-api stubs (e.g. android.view.IWindowManager).
-keep class android.** { *; }
-keep class android.**$* { *; }
-keep class com.android.** { *; }
-keep class com.android.**$* { *; }
-dontwarn android.**
-dontwarn com.android.**

# JNI entry point resolved by name from the native diagnostics bridge.
-keepclasseswithmembers class xtr.keymapper.log.XtLogger {
    public static int logNative(int, int, java.lang.String);
}
