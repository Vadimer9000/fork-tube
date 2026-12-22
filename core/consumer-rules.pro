# Consumer ProGuard rules for ForkTube core
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
