-keep class com.spotshield.browser.shields.NativeAdblockBridge { *; }
-keep class com.spotshield.browser.browser.PlaybackJsBridge { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
