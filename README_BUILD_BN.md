# Daily Income — Android Studio বিল্ড গাইড

## যা যা সেট করা আছে
- **Unity Ads SDK 4.7.0** (`mavenCentral()` + `com.unity3d.ads:unity-ads:4.7.0`)
- **Game ID**: `800545130` | **Placement ID**: `BP Rewarded_Android` | **Test Mode**: `false`
- **Java 1.8 compileOptions** ও **R8/ProGuard** সিকিউরিটি (`minifyEnabled true`, `shrinkResources true`, `allowBackup="false"`)
- **সাদা সাইডবার**, নোটবুক বাটন রিমুভ, হোম হেডার থেকে লগআউট ও চেক-ইন রিমুভ, বাংলা হ্যাঁ/না লগআউট কনফার্মেশন
- **সেন্টার্ড নোটিফিকেশন মডাল** এবং **Android NotificationManager** পুশ নোটিফিকেশন সাপোর্ট
- **ফার্স্ট ইনকাম (৩০ বিজ্ঞাপন/দিন)**: দেখা শেষ হলে অটোমেটিক সরে যায়, ২৪ ঘণ্টা পর রিসেট হয়
- **পার-ইউজার গিফট কোড এক্সক্লুসিভিটি**, **এক ফোনে এক অ্যাকাউন্ট** ডিভাইস ফিঙ্গারপ্রিন্ট ও রুট ডিটেকশন
- **হার্ডেনড Firebase RTDB Rules**: `firebase/database.rules.json`

## APK / Play Store AAB বানানোর ধাপ
1. Android Studio চালু করে **Open** ক্লিক করুন এবং এই ফোল্ডারটি সিলেক্ট করুন।
2. Gradle Sync শেষ হতে দিন।
3. Play Store-এর জন্য রিলিজ সাইনিং করতে `keystore.properties.example` ফাইলটি কপি করে `keystore.properties` নামে সেভ করুন এবং আপনার নিজস্ব `.jks` কী-স্টোর পাসওয়ার্ড দিন।
4. **Build → Generate Signed Bundle / APK** থেকে:
   - টেস্ট করার জন্য **APK** তৈরি করুন।
   - Google Play Store-এর জন্য **Android App Bundle (.aab)** তৈরি করুন।
5. Firebase Console → Realtime Database → **Rules** ট্যাবে `firebase/database.rules.json` এর রুলসগুলো পেস্ট করে **Publish** করুন।
