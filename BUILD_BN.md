# Daily Income — Android Studio বিল্ড গাইড

1. Android Studio-তে **File → Open** করে এই `DailyIncome` ফোল্ডারটি খুলুন, তারপর **Sync Now** চাপুন (ইন্টারনেট লাগবে)।
2. **Build → Build APK(s)** চাপলেই ডিবাগ APK তৈরি হবে। ফোনে ইনস্টল করে বিজ্ঞাপন দেখতে পারবেন।
3. Play Store-এর জন্য:
   - `./generate-keystore.sh` চালিয়ে `release.jks` বানান এবং `keystore.properties` লিখুন (স্ক্রিপ্টে নির্দেশ আছে)।
   - **Build → Generate Signed Bundle / APK** থেকে AAB বানান।
   - keystore ও পাসওয়ার্ড হারালে অ্যাপ আপডেট দেওয়া যাবে না, তাই নিরাপদ ব্যাকআপ রাখুন। কাউকে দেবেন না।
4. Unity SDK `4.12.5` দেওয়া আছে। Sync-এ সমস্যা হলে `app/build.gradle`-এ ভার্সন বদলান।
5. `index.html` আপডেট করলে `app/src/main/assets/index.html` প্রতিস্থাপন করুন।

## জানা সীমাবদ্ধতা
- অ্যাপ বন্ধ থাকলে নোটিফিকেশন পেতে Firebase Cloud Messaging (google-services.json + সার্ভার) লাগবে। এখনকার নোটিফিকেশন অ্যাপ চালু বা ব্যাকগ্রাউন্ডে থাকলে কাজ করে।
- টাকা যোগ ও উইথড্রর নিরাপত্তার জন্য Firebase Security Rules ও Cloud Functions দরকার, শুধু অ্যাপ কোডে এটা সম্পূর্ণ নিরাপদ হয় না।
- Android Wrapper-এ গ্র্যাডল wrapper jar নেই। Android Studio নিজে ডাউনলোড করে নেবে।
