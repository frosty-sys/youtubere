# Keep JavaScriptInterface bridges intact when R8 minification is enabled in release builds
-keepattributes *Annotation*
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.frostysys.youtube.re.webview.YouTubeJsBridge { *; }
-keep class com.frostysys.youtube.re.ui.components.SosDownloadBridge { *; }
-keep class com.frostysys.youtube.re.playback.** { *; }
-keepattributes SourceFile,LineNumberTable

# Ignore optional TLS providers referenced by OkHttp on Android
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
