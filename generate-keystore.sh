#!/bin/bash
# একবার চালান। এই ফাইলগুলো (keystore + keystore.properties) কাউকে দেবেন না, ব্যাকআপ রাখুন।
keytool -genkeypair -v -keystore release.jks -alias dailyincome -keyalg RSA -keysize 2048 -validity 10000
echo "এখন keystore.properties ফাইলে এই চারটি লাইন লিখুন:"
echo "storeFile=release.jks"
echo "storePassword=<আপনার পাসওয়ার্ড>"
echo "keyAlias=dailyincome"
echo "keyPassword=<আপনার পাসওয়ার্ড>"
