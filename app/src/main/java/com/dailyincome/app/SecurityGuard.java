package com.dailyincome.app;

import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public class SecurityGuard {
    public static String getDeviceFingerprint(Context context) {
        String androidId = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ANDROID_ID);
        if (androidId == null) androidId = "unknown";
        String raw = androidId + "|" + Build.BRAND + "|" + Build.MODEL + "|" + Build.DEVICE;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(12, digest.length); i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(raw.hashCode());
        }
    }

    public static String getDeviceModel() {
        return Build.MANUFACTURER + " " + Build.MODEL;
    }

    public static boolean isRooted() {
        String[] paths = {
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/system/app/Superuser.apk"
        };
        for (String p : paths) {
            if (new File(p).exists()) return true;
        }
        return false;
    }
}
