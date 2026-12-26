# Daily Income — সম্পূর্ণ আপডেট করা Android Studio বিল্ড গাইড

## এই জিপে যেসব সমস্যা ঠিক করা হয়েছে
1. **Unity Ads SDK 4.12.0** (`4.7.0` থেকে আপগ্রেড করা হয়েছে) — দ্রুত লোডিং ও কম ক্র্যাশ।
2. **Placement ID ফিক্স:** স্পেসসহ `BP BP_Rewarded_Android` বদলে আসল `BP_Rewarded_Android` বসানো হয়েছে; ভুল আইডি এলেও অটোমেটিক `BP_Rewarded_Android`-এ ফিরে যাবে।
3. **বিজ্ঞাপন লোড-অপেক্ষা কিউ:** অ্যাড লোড হওয়ার আগে বাটনে চাপ দিলে এখন অপেক্ষা করে এবং লোড শেষ হলেই অটোমেটিক বিজ্ঞাপন দেখায়।
4. **সঠিক চালু হওয়ার ক্রম:** আগে `WebView` পেজ লোড হয়, তারপর `onPageFinished()`-এ একবারই `UnityAds.initialize` চলে (দুইবার চালু হওয়ার ঝুঁকি নেই)।
5. **পুরোনো ফোনের PNG আইকন (API 23–25):** `mipmap-mdpi/hdpi/xhdpi/xxhdpi/xxxhdpi` ফোল্ডারে আসল PNG `ic_launcher.png` ও `ic_launcher_round.png` যোগ করা হয়েছে।
6. **ভার্চুয়াল HTTPS অরিজিন (`WebViewAssetLoader`):** `file://` বদলে `https://appassets.androidplatform.net/assets/index.html` ব্যবহার করা হয়েছে—তাই Google Sign-In ও Firebase Auth ঠিকমতো কাজ করে এবং কোনো কুকি এরর আসে না।
7. **সম্পূর্ণ সাদা সাইডবার, নোটবুক/চেক-ইন/হেডার লগআউট হাইড, বাংলা হ্যাঁ/না লগআউট কনফার্মেশন ও সেন্টার্ড নোটিফিকেশন।**
8. **হার্ডেনড Firebase RTDB Rules:** `firebase/database.rules.json`-এ `balance`, `totalEarned` ও `giftCodeClaims` সরাসরি ফোন থেকে বাড়ানো বন্ধ করা হয়েছে এবং দৈনিক আয়ের সীমা `500` টাকা রাখা হয়েছে।
9. **AI সাপোর্ট ও AI এনআইডি হুক:** `window.DI_API_BASE`-এ আপনার সার্ভার URL সেট করলে APK থেকে সরাসরি Gemini AI সাপোর্ট ও NID যাচাই কাজ করবে।

## আপনার নিজের কনসোল থেকে যে ৪টি কাজ করতে হবে
1. **সাইন কী-স্টোর:** Android Studio → *Build → Generate Signed Bundle / APK → Create new...* দিয়ে নিজের `.jks` ফাইল তৈরি করুন (এটি কখনো হারাবেন না!) এবং `keystore.properties.example` কপি করে `keystore.properties` নামে সেভ করুন।
2. **Firebase `google-services.json`:** Firebase Console (`daily-income-b7e3b`) থেকে `google-services.json` নামিয়ে `app/` ফোল্ডারে রাখুন; এরপর `app/build.gradle`, `build.gradle`, ও `AndroidManifest.xml`-এ FCM লাইনগুলো আনকমেন্ট করুন এবং `DailyIncomeMessagingService.java.example`-কে `.java` নামে রিনেম করুন।
3. **Firebase Authorized Domains:** Firebase Console → Authentication → Settings → Authorized domains-এ **`appassets.androidplatform.net`** যোগ করুন (Google Sign-In-এর জন্য)।
4. **Unity Dashboard ও ভার্সন কোড:** Unity Dashboard-এ Game ID `800553462` এবং Placement ID `BP_Rewarded_Android` লাইভ আছে কিনা যাচাই করুন; টেস্ট শেষে `testMode` বন্ধ করুন এবং প্রতি নতুন Play Store আপডেটে `app/build.gradle`-এ `versionCode` ১ করে বাড়ান (`1 → 2 → 3`)।

## সর্বশেষ আপডেট (২২ ডিসেম্বর ২০২৬)
- targetSdk/compileSdk 36, AGP 8.9.1, Gradle 8.11.1 (JDK 17)।
- সাইনিং কী তৈরি আছে: release-keystore.jks + keystore.properties। দুটোই নিরাপদে ব্যাকআপ রাখুন, কাউকে দেবেন না, Git-এ তুলবেন না। আগে অন্য কী দিয়ে অ্যাপ প্রকাশ করে থাকলে সেই পুরোনো কী ব্যবহার করুন।
- নতুন firebase/database.rules.json Publish করার আগে পুরোনো রুল কপি করে রাখুন এবং অ্যাডমিন প্যানেল টেস্ট করুন।

## InMobi মিডিয়েশন (২৭ ডিসেম্বর ২০২৬)
- যোগ হয়েছে: com.unity3d.ads-mediation:inmobi-adapter:5.14.0 এবং com.inmobi.monetization:inmobi-ads-kotlin:11.6.0। LevelPlay 9.8.0 ও Unity Ads Adapter 5.17.0 অপরিবর্তিত।
- InMobi অ্যাকাউন্টে অ্যাপ ও Rewarded placement তৈরি করুন, তারপর LevelPlay Dashboard → Mediation → Setup → SDK Networks-এ InMobi-র Account ID, API Key ও Placement ID দিয়ে Active করুন।
- InMobi ও LevelPlay-এর দেওয়া লাইনগুলো আপনার ডেভেলপার ওয়েবসাইটের app-ads.txt-এ যোগ করুন।
- InMobiAdActivity অ্যাডাপ্টারের AAR থেকেই Manifest-এ যুক্ত হয়।
- যাচাই: Android Studio-তে Debug ও Release দুটোই বিল্ড করুন; LevelPlay Test Suite বা টেস্ট ডিভাইস দিয়ে দুই নেটওয়ার্ক পরীক্ষা করুন। Debug বিল্ডের প্যাকেজ com.dailyincome.app.debug, তাই আসল বিজ্ঞাপন পরীক্ষা Release বিল্ডে করুন।
