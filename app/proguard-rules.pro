# Keep JavascriptInterface methods invoked from YouTube WebView bridge
-keepclassmembers class com.adguardtube.app.MainActivity$AdGuardTubeBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
