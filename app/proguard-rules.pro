# Keep WebView JS Bridge methods intact
-keepattributes *Annotation*
-keepclassmembers class com.dailyincome.app.MainActivity$UnityAdsBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class com.dailyincome.app.MainActivity$AndroidBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# Unity Ads SDK 4.12.0 keep rules
-keepattributes SourceFile,LineNumberTable
-keepattributes JavascriptInterface
-keep class com.unity3d.ads.** { *; }
-keep class com.unity3d.services.** { *; }
-dontwarn com.unity3d.ads.**
-dontwarn com.unity3d.services.**
