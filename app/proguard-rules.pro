-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

## Rules for NewPipeExtractor / Rhino JS deciphering
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
