# Keep app classes & BuildConfig intact
-keep class com.dailyincome.app.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable,JavascriptInterface

# Keep WebView JS Bridge methods intact
-keepclassmembers class com.dailyincome.app.MainActivity$UnityAdsBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class com.dailyincome.app.MainActivity$AndroidBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep AndroidX WebKit (WebViewAssetLoader), AppCompat, MultiDex
-keep class androidx.webkit.** { *; }
-keep class androidx.multidex.** { *; }
-keep class androidx.core.** { *; }
-keep class androidx.appcompat.** { *; }

# Keep Kotlin stdlib / coroutines / Unity Ads SDK 4.12.0 reflection classes
-keep class kotlin.** { *; }
-keep class kotlinx.** { *; }
-keep class com.unity3d.ads.** { *; }
-keep class com.unity3d.services.** { *; }
-keep class com.google.protobuf.** { *; }
-keep class okhttp3.** { *; }
-keep class okio.** { *; }

-dontwarn kotlin.**
-dontwarn kotlinx.**
-dontwarn com.unity3d.**
-dontwarn androidx.webkit.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn com.google.protobuf.**
-dontwarn java.lang.invoke.**
-dontwarn **

-keep class com.unity3d.mediation.** { *; }
-keep class com.ironsource.** { *; }
-dontwarn com.ironsource.**

# InMobi (LevelPlay adapter)
-keep class com.inmobi.** { *; }
-dontwarn com.inmobi.**
-dontwarn com.squareup.picasso.**
-dontwarn com.squareup.okhttp.**
