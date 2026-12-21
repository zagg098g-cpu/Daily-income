package com.dailyincome.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;
import android.webkit.JavascriptInterface;

import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

/**
 * Native Android bridge providing:
 *  1) Real Phone Top-Bar Notifications (AndroidNotifications)
 *  2) Stable Hardware ANDROID_ID for 1-device = 1-account protection (AndroidDevice)
 */
public class AppNativeBridge {

    public static final String CHANNEL_ID = "daily_income_alerts";
    public static final int REQ_NOTIF_PERMISSION = 1042;

    private final Activity activity;
    private final Class<?> launchActivityClass;

    public AppNativeBridge(Activity activity, Class<?> launchActivityClass) {
        this.activity = activity;
        this.launchActivityClass = launchActivityClass;
        createNotificationChannel();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Daily Income Notifications",
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Admin announcements and security alerts");
            NotificationManager manager = (NotificationManager) activity.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    @JavascriptInterface
    public void requestPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.runOnUiThread(() -> {
                if (ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(
                            activity,
                            new String[]{Manifest.permission.POST_NOTIFICATIONS},
                            REQ_NOTIF_PERMISSION
                    );
                }
            });
        }
    }

    @JavascriptInterface
    public void show(String title, String body, String idTag) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermission();
            return;
        }
        createNotificationChannel();
        Intent intent = new Intent(activity, launchActivityClass);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pendingIntent = PendingIntent.getActivity(activity, 0, intent, flags);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(activity, CHANNEL_ID)
                .setSmallIcon(activity.getApplicationInfo().icon)
                .setContentTitle(title != null && !title.isEmpty() ? title : "Daily Income")
                .setContentText(body != null ? body : "")
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body != null ? body : ""))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent);

        NotificationManager manager = (NotificationManager) activity.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            int notifId = (idTag != null && !idTag.isEmpty()) ? idTag.hashCode() : (int) (System.currentTimeMillis() & 0xfffffff);
            manager.notify(notifId, builder.build());
        }
    }

    @SuppressLint("HardwareIds")
    @JavascriptInterface
    public String getDeviceId() {
        try {
            String androidId = Settings.Secure.getString(
                    activity.getContentResolver(),
                    Settings.Secure.ANDROID_ID
            );
            return androidId != null ? androidId : "";
        } catch (Exception e) {
            return "";
        }
    }

    @JavascriptInterface
    public String getDeviceInfo() {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("brand", Build.BRAND);
            o.put("manufacturer", Build.MANUFACTURER);
            o.put("model", Build.MODEL);
            o.put("androidVersion", Build.VERSION.RELEASE);
            o.put("sdk", Build.VERSION.SDK_INT);
            o.put("language", java.util.Locale.getDefault().toString());
            o.put("timezone", java.util.TimeZone.getDefault().getID());
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }
}
