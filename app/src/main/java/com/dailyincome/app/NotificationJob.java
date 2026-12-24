package com.dailyincome.app;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Iterator;

/** অ্যাপ বন্ধ থাকলে প্রায় ১৫ মিনিট পরপর অ্যাডমিনের ব্রডকাস্ট নোটিফিকেশন দেখে (সার্ভার লাগে না) */
public class NotificationJob extends JobService {
    static volatile boolean appAlive = false;

    private static final String FEED =
            "https://daily-income-b7e3b-default-rtdb.asia-southeast1.firebasedatabase.app/notifications.json"
            + "?orderBy=%22%24key%22&limitToLast=5";

    static void schedule(Context c) {
        SharedPreferences p = c.getSharedPreferences("di_notif", MODE_PRIVATE);
        if (!p.contains("last")) p.edit().putLong("last", System.currentTimeMillis()).apply();
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null || js.getPendingJob(77) != null) return;
        js.schedule(new JobInfo.Builder(77, new ComponentName(c, NotificationJob.class))
                .setPeriodic(15 * 60 * 1000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build());
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        new Thread(() -> {
            try {
                check();
            } catch (Exception ignored) {
            }
            jobFinished(params, false);
        }).start();
        return true;
    }

    private void check() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(FEED).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        if (c.getResponseCode() != 200) return;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) {
            byte[] b = new byte[4096];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
        }
        JSONObject all = new JSONObject(out.toString("UTF-8"));
        SharedPreferences p = getSharedPreferences("di_notif", MODE_PRIVATE);
        long last = p.getLong("last", 0), newest = last;
        for (Iterator<String> it = all.keys(); it.hasNext(); ) {
            JSONObject o = all.optJSONObject(it.next());
            if (o == null || !o.optBoolean("active", true)) continue;
            long ts = o.optLong("timestamp", 0);
            if (ts <= last) continue;
            newest = Math.max(newest, ts);
            if (!appAlive) {
                NotificationHelper.ensureChannel(this);
                NotificationHelper.show(this, o.optString("title", "Daily Income"), o.optString("body", ""));
            }
        }
        p.edit().putLong("last", newest).apply();
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
