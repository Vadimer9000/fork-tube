# Consumer ProGuard rules for ForkTube core
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
