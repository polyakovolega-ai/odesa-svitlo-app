# Keep JS bridge methods
-keepclassmembers class ua.odesa.svitlo.MainActivity$WebAppBridge {
    @android.webkit.JavascriptInterface <methods>;
}
