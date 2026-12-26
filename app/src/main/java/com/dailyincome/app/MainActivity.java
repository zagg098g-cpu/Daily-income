package com.dailyincome.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.webkit.WebViewAssetLoader;

public class MainActivity extends AppCompatActivity {
    private static final String SAFE_PLACEMENT_FALLBACK = "BP_Rewarded_Android";
    private WebView webView;
    private WebViewAssetLoader assetLoader;
    private String unityGameId = BuildConfig.UNITY_GAME_ID;
    private String defaultPlacementId = sanitizePlacement(BuildConfig.UNITY_PLACEMENT_ID);
    private boolean testMode = BuildConfig.UNITY_TEST_MODE;

    // Single-init & load/show synchronization guards
    private boolean unityInitStarted = false;
    private boolean isRewardedLoaded = false;
    private boolean isRewardedLoading = false;
    private String pendingShowPlacement = null;
    private int loadRetries = 0;

    private ValueCallback<Uri[]> filePathCallback;

    private final ActivityResultLauncher<String> notifPermissionLauncher =
        registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {});

    private final ActivityResultLauncher<Intent> googleLauncher =
        registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            try {
                String token = com.google.android.gms.auth.api.signin.GoogleSignIn
                        .getSignedInAccountFromIntent(result.getData())
                        .getResult(com.google.android.gms.common.api.ApiException.class).getIdToken();
                emitJs("window.onGoogleToken && window.onGoogleToken(" + quoteJs(token) + ");");
            } catch (com.google.android.gms.common.api.ApiException e) {
                emitJs("window.onGoogleError && window.onGoogleError(" + quoteJs("code " + e.getStatusCode()) + ");");
            }
        });

    private final ActivityResultLauncher<Intent> fileChooserLauncher =
        registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (filePathCallback == null) return;
            Uri[] results = null;
            if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                Uri dataUri = result.getData().getData();
                if (dataUri != null) results = new Uri[]{ dataUri };
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        });

    private static String sanitizePlacement(String raw) {
        if (raw == null) return SAFE_PLACEMENT_FALLBACK;
        String trimmed = raw.trim();
        // Unity Placement IDs never contain spaces (e.g. "BP BP_Rewarded_Android" is a display name)
        if (trimmed.isEmpty() || trimmed.contains(" ")) {
            return SAFE_PLACEMENT_FALLBACK;
        }
        return trimmed;
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Save crash diagnostics gracefully instead of silently closing on unexpected device/ROM issues
        try {
            setContentView(R.layout.activity_main);
            webView = findViewById(R.id.webView);
            webView.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            // অ্যাপ খোলার সাথে সাথেই বিজ্ঞাপন প্রস্তুত করা শুরু
            initUnityAdsOnce(BuildConfig.UNITY_GAME_ID, false);
            // Android 15+ edge-to-edge: keep the UI clear of status bar, nav bar and keyboard
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content), (v, insets) -> {
                androidx.core.graphics.Insets b = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()
                    | androidx.core.view.WindowInsetsCompat.Type.displayCutout() | androidx.core.view.WindowInsetsCompat.Type.ime());
                v.setPadding(b.left, b.top, b.right, b.bottom);
                return androidx.core.view.WindowInsetsCompat.CONSUMED;
            });
            androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView()).setAppearanceLightStatusBars(true);
        } catch (Throwable t) {
            showFallbackError("Layout init error: " + t.getMessage());
            return;
        }

        try {
            NotificationHelper.ensureChannel(this);
            NotificationJob.appAlive = true;
            NotificationJob.schedule(getApplicationContext());
        } catch (Throwable ignored) {}

        // Request POST_NOTIFICATIONS safely after view is attached (Android 13+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && webView != null) {
            webView.post(() -> {
                try {
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
                    }
                } catch (Throwable ignored) {}
            });
        }

        // Virtual HTTPS origin via WebViewAssetLoader (with safe file:// fallback for legacy WebViews)
        boolean useAssetLoader = false;
        try {
            assetLoader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();
            useAssetLoader = (assetLoader != null);
        } catch (Throwable ignored) {
            assetLoader = null;
            useAssetLoader = false;
        }

        try {
            CookieManager cookieManager = CookieManager.getInstance();
            cookieManager.setAcceptCookie(true);
            cookieManager.setAcceptThirdPartyCookies(webView, true);
        } catch (Throwable ignored) {}

        try {
            WebSettings ws = webView.getSettings();
            ws.setJavaScriptEnabled(true);
            ws.setJavaScriptCanOpenWindowsAutomatically(true);
            ws.setDomStorageEnabled(true);
            ws.setDatabaseEnabled(true);
            ws.setAllowFileAccess(!useAssetLoader);
            ws.setAllowContentAccess(true);
            ws.setMediaPlaybackRequiresUserGesture(false);
            ws.setCacheMode(WebSettings.LOAD_DEFAULT);

            webView.addJavascriptInterface(new UnityAdsBridge(), "UnityAdsBridge");
            webView.addJavascriptInterface(new AndroidBridge(), "Android");

            final boolean assetLoaderReady = useAssetLoader;
            webView.setWebViewClient(new WebViewClient() {
                @Override
                public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                    if (assetLoaderReady && assetLoader != null && request != null && request.getUrl() != null) {
                        try {
                            WebResourceResponse local = assetLoader.shouldInterceptRequest(request.getUrl());
                            if (local != null) return local;
                        } catch (Throwable ignored) {
                            return null;
                        }
                    }
                    return cachedStatic(request);
                }

                @Override
                public void onPageFinished(WebView view, String url) {
                    super.onPageFinished(view, url);
                    // Initialize Unity Ads AFTER the WebView page is ready so callbacks never get lost
                    initUnityAdsOnce(unityGameId, testMode);
                }

                @Override
                public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    if (request == null || request.getUrl() == null) return false;
                    Uri uri = request.getUrl();
                    String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
                    if ("http".equals(scheme) || "https".equals(scheme)) {
                        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
                        if (host.equals("appassets.androidplatform.net")
                            || host.contains("daily-income")
                            || host.contains("firebase")
                            || host.contains("accounts.google.com")
                            || host.contains("gstatic")
                            || host.contains("googleapis")) {
                            return false;
                        }
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, uri));
                        } catch (Throwable ignored) {}
                        return true;
                    }
                    return false;
                }

                @Override
                public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                    // নিজে থেকেই পেজ আবার চালু হবে, ব্যবহারকারী কোনো এরর দেখবেন না
                    webView = null;
                    recreate();
                    return true;
                }
            });

            webView.setWebChromeClient(new WebChromeClient() {
                @Override
                public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                    if (filePathCallback != null) {
                        try { filePathCallback.onReceiveValue(null); } catch (Throwable ignored) {}
                    }
                    filePathCallback = callback;
                    try {
                        Intent intent = params.createIntent();
                        fileChooserLauncher.launch(intent);
                        return true;
                    } catch (Throwable e) {
                        filePathCallback = null;
                        return false;
                    }
                }
            });

            if (useAssetLoader) {
                webView.loadUrl("https://appassets.androidplatform.net/assets/index.html");
            } else {
                webView.loadUrl("file:///android_asset/index.html");
            }
        } catch (Throwable t) {
            showFallbackError("WebView startup error: " + t.getMessage());
        }
    }

    private void showFallbackError(String reason) {
        try {
            android.widget.TextView tv = new android.widget.TextView(this);
            tv.setText("Daily Income Error:\n" + reason + "\n\nPlease update Android System WebView and reopen.");
            tv.setPadding(48, 96, 48, 48);
            tv.setTextSize(15);
            tv.setTextColor(android.graphics.Color.parseColor("#1E293B"));
            tv.setBackgroundColor(android.graphics.Color.parseColor("#F3F5F9"));
            setContentView(tv);
        } catch (Throwable ignored) {}
    }

    // LevelPlay (Unity mediation): BP_ bidding placement শুধু mediation দিয়ে চলে
    private String levelPlayAppKey = BuildConfig.LEVELPLAY_APP_KEY;
    private String levelPlayAdUnitId = BuildConfig.LEVELPLAY_AD_UNIT_ID;
    private boolean levelPlayReady = false;
    private boolean rewardGiven = false;
    private int showSeq = 0;
    private com.unity3d.mediation.rewarded.LevelPlayRewardedAd rewardedAd;

    private com.unity3d.mediation.interstitial.LevelPlayInterstitialAd interstitialAd;
    private String interstitialId = BuildConfig.LEVELPLAY_INTERSTITIAL_ID;
    private long lastInterstitial = 0;
    private long wantInterstitialUntil = 0;
    private String interstitialError = "";

    private void interstitial(boolean show) {
        if (!levelPlayReady || interstitialId.isEmpty()) return;
        try {
            if (interstitialAd == null) {
                interstitialAd = new com.unity3d.mediation.interstitial.LevelPlayInterstitialAd(interstitialId);
                interstitialAd.setListener(new com.unity3d.mediation.interstitial.LevelPlayInterstitialAdListener() {
                    @Override public void onAdLoaded(com.unity3d.mediation.LevelPlayAdInfo info) {
                        runOnUiThread(() -> {
                            interstitialError = "";
                            // চাওয়ার ৮ সেকেন্ডের মধ্যে লোড হলে দেখানো হবে
                            if (System.currentTimeMillis() < wantInterstitialUntil) interstitial(true);
                        });
                    }
                    @Override public void onAdLoadFailed(com.unity3d.mediation.LevelPlayAdError error) {
                        android.util.Log.w("Interstitial", error.getErrorMessage());
                        interstitialError = error.getErrorCode() + " - " + error.getErrorMessage();
                        runOnUiThread(() -> reportInterstitial());
                    }
                    @Override public void onAdDisplayed(com.unity3d.mediation.LevelPlayAdInfo info) {}
                    @Override public void onAdDisplayFailed(com.unity3d.mediation.LevelPlayAdError error, com.unity3d.mediation.LevelPlayAdInfo info) {
                        interstitialAd.loadAd();
                    }
                    @Override public void onAdClicked(com.unity3d.mediation.LevelPlayAdInfo info) {}
                    @Override public void onAdClosed(com.unity3d.mediation.LevelPlayAdInfo info) { interstitialAd.loadAd(); }
                    @Override public void onAdInfoChanged(com.unity3d.mediation.LevelPlayAdInfo info) {}
                });
                interstitialAd.loadAd();
                return;
            }
            if (!interstitialAd.isAdReady()) {
                if (show) wantInterstitialUntil = System.currentTimeMillis() + 8000;
                interstitialAd.loadAd();
            } else if (show && System.currentTimeMillis() - lastInterstitial > 30000) {
                lastInterstitial = System.currentTimeMillis();
                wantInterstitialUntil = 0;
                interstitialAd.showAd(this);
            }
        } catch (Throwable t) {
            android.util.Log.w("Interstitial", String.valueOf(t.getMessage()));
        }
    }

    private void reportInterstitial() {
        if (System.currentTimeMillis() < wantInterstitialUntil && !interstitialError.isEmpty()) {
            wantInterstitialUntil = 0;
            emitJs("window.onInterstitialFailed && window.onInterstitialFailed(" + quoteJs(interstitialError) + ");");
        }
    }

    private void adFailed(String reason) {
        pendingShowPlacement = null;
        emitJs("window.onUnityAdFailed && window.onUnityAdFailed(" + quoteJs(reason) + ");");
    }

    private synchronized void initUnityAdsOnce(String gameId, boolean isTest) {
        if (unityInitStarted || levelPlayAppKey.isEmpty() || levelPlayAdUnitId.isEmpty()) return;
        unityInitStarted = true;
        try {
            com.unity3d.mediation.LevelPlay.init(this,
                new com.unity3d.mediation.LevelPlayInitRequest.Builder(levelPlayAppKey).build(),
                new com.unity3d.mediation.LevelPlayInitListener() {
                    @Override
                    public void onInitSuccess(com.unity3d.mediation.LevelPlayConfiguration c) {
                        runOnUiThread(() -> { levelPlayReady = true; interstitial(false); createRewardedAd(); loadRewardedAd(defaultPlacementId); });
                    }

                    @Override
                    public void onInitFailed(com.unity3d.mediation.LevelPlayInitError error) {
                        runOnUiThread(() -> { unityInitStarted = false; adFailed("INIT " + error.getErrorMessage()); });
                    }
                });
        } catch (Throwable t) {
            unityInitStarted = false;
            adFailed("INIT " + t.getMessage());
        }
    }

    private void createRewardedAd() {
        rewardedAd = new com.unity3d.mediation.rewarded.LevelPlayRewardedAd(levelPlayAdUnitId);
        rewardedAd.setListener(new com.unity3d.mediation.rewarded.LevelPlayRewardedAdListener() {
            @Override
            public void onAdLoaded(com.unity3d.mediation.LevelPlayAdInfo info) {
                runOnUiThread(() -> {
                    isRewardedLoading = false;
                    isRewardedLoaded = true;
                    loadRetries = 0;
                    if (pendingShowPlacement != null) {
                        pendingShowPlacement = null;
                        showRewardedAdNow(null);
                    }
                });
            }

            @Override
            public void onAdLoadFailed(com.unity3d.mediation.LevelPlayAdError error) {
                runOnUiThread(() -> {
                    isRewardedLoading = false;
                    isRewardedLoaded = false;
                    if (loadRetries < 2) {
                        loadRetries++;
                        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> loadRewardedAd(null), 4000);
                        return;
                    }
                    loadRetries = 0;
                    adFailed("LOAD " + error.getErrorCode() + " - " + error.getErrorMessage());
                });
            }

            @Override
            public void onAdDisplayed(com.unity3d.mediation.LevelPlayAdInfo info) {
                emitJs("window.onUnityAdStarted && window.onUnityAdStarted();");
            }

            @Override
            public void onAdRewarded(com.unity3d.mediation.rewarded.LevelPlayReward reward, com.unity3d.mediation.LevelPlayAdInfo info) {
                runOnUiThread(() -> {
                    if (rewardGiven) return;
                    rewardGiven = true;
                    emitJs("window.onUnityAdRewarded && window.onUnityAdRewarded();");
                });
            }

            @Override
            public void onAdDisplayFailed(com.unity3d.mediation.LevelPlayAdError error, com.unity3d.mediation.LevelPlayAdInfo info) {
                runOnUiThread(() -> { adFailed("SHOW " + error.getErrorMessage()); loadRewardedAd(null); });
            }

            @Override
            public void onAdClosed(com.unity3d.mediation.LevelPlayAdInfo info) {
                // রিওয়ার্ড callback কখনো close-এর পরে আসে, তাই একটু অপেক্ষা
                final int closedSeq = showSeq;
                runOnUiThread(() -> loadRewardedAd(null));
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                    // এর মধ্যে নতুন বিজ্ঞাপন শুরু হলে পুরোনো টাইমার কিছু করবে না
                    if (closedSeq == showSeq && !rewardGiven) emitJs("window.onUnityAdSkipped && window.onUnityAdSkipped();");
                }, 5000);
            }

            @Override
            public void onAdClicked(com.unity3d.mediation.LevelPlayAdInfo info) {}

            @Override
            public void onAdInfoChanged(com.unity3d.mediation.LevelPlayAdInfo info) {}
        });
    }

    private void loadRewardedAd(String placementId) {
        if (!levelPlayReady || rewardedAd == null || isRewardedLoading || isRewardedLoaded) return;
        isRewardedLoading = true;
        rewardedAd.loadAd();
    }

    private void requestShowRewardedAd(String placementId) {
        runOnUiThread(() -> {
            if (levelPlayAppKey.isEmpty() || levelPlayAdUnitId.isEmpty()) {
                adFailed("LevelPlay App Key / Ad Unit ID সেট করা নেই");
            } else if (levelPlayReady && rewardedAd.isAdReady()) {
                showRewardedAdNow(null);
            } else {
                pendingShowPlacement = "rewarded";
                isRewardedLoaded = false;
                if (levelPlayReady) loadRewardedAd(null); else initUnityAdsOnce(unityGameId, testMode);
            }
        });
    }

    private void showRewardedAdNow(String pid) {
        isRewardedLoaded = false;
        rewardGiven = false;
        showSeq++;
        try {
            rewardedAd.showAd(this);
        } catch (Throwable t) {
            adFailed("SHOW " + t.getMessage());
        }
    }

    // লাইব্রেরি ও ফন্ট একবার ডাউনলোড হলে ফোন থেকেই লোড হয় (৭ দিন পর রিফ্রেশ)
    private android.webkit.WebResourceResponse cachedStatic(WebResourceRequest req) {
        try {
            android.net.Uri u = req.getUrl();
            String url = u.toString(), host = String.valueOf(u.getHost());
            boolean lib = (host.equals("www.gstatic.com") && url.contains("/firebasejs/"))
                    || host.equals("cdn.tailwindcss.com") || host.equals("cdnjs.cloudflare.com")
                    || host.equals("cdn.jsdelivr.net") || host.equals("fonts.gstatic.com");
            if (!lib || !"GET".equals(req.getMethod())) return null;
            String path = String.valueOf(u.getPath());
            String mime = host.equals("cdn.tailwindcss.com") || path.endsWith(".js") ? "application/javascript"
                    : path.endsWith(".css") ? "text/css" : path.endsWith(".woff2") ? "font/woff2"
                    : path.endsWith(".woff") ? "font/woff" : path.endsWith(".ttf") ? "font/ttf" : null;
            if (mime == null) return null;
            java.io.File f = new java.io.File(getFilesDir(), "lib_" + java.util.UUID.nameUUIDFromBytes(url.getBytes("UTF-8")));
            if (!f.exists() || System.currentTimeMillis() - f.lastModified() > 7L * 86400000L) {
                try {
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(15000);
                    c.setRequestProperty("User-Agent", req.getRequestHeaders().get("User-Agent"));
                    if (c.getResponseCode() == 200) {
                        java.io.File tmp = java.io.File.createTempFile("dl", null, getCacheDir());
                        try (java.io.InputStream in = c.getInputStream(); java.io.OutputStream out = new java.io.FileOutputStream(tmp)) {
                            byte[] buf = new byte[16384];
                            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                        }
                        tmp.renameTo(f);
                    }
                } catch (java.io.IOException ignored) {}
            }
            if (!f.exists()) return null;
            android.webkit.WebResourceResponse res = new android.webkit.WebResourceResponse(mime, "UTF-8", new java.io.FileInputStream(f));
            java.util.Map<String, String> h = new java.util.HashMap<>();
            h.put("Access-Control-Allow-Origin", "*");
            res.setResponseHeaders(h);
            return res;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Override
    protected void onDestroy() {
        NotificationJob.appAlive = false;
        super.onDestroy();
    }

    @Override
    protected void onStart() {
        super.onStart();
        NotificationJob.appAlive = true;
    }

    @Override
    protected void onStop() {
        NotificationJob.appAlive = false;
        super.onStop();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            CookieManager.getInstance().flush();
        } catch (Throwable ignored) {}
    }

    private void emitJs(String js) {
        runOnUiThread(() -> {
            try {
                if (!isFinishing() && !isDestroyed() && webView != null) {
                    webView.evaluateJavascript(js, null);
                }
            } catch (Throwable ignored) {}
        });
    }

    private String quoteJs(String s) {
        if (s == null) return "\"\"";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") + "\"";
    }

    public class UnityAdsBridge {
        @JavascriptInterface
        public void initialize(String gameId, boolean isTest) {
            runOnUiThread(() -> initUnityAdsOnce(gameId, isTest));
        }

        @JavascriptInterface
        public void setLevelPlay(String appKey, String adUnitId) {
            runOnUiThread(() -> {
                if (unityInitStarted) return;
                if (appKey != null && !appKey.trim().isEmpty()) levelPlayAppKey = appKey.trim();
                if (adUnitId != null && !adUnitId.trim().isEmpty()) levelPlayAdUnitId = adUnitId.trim();
                initUnityAdsOnce(unityGameId, testMode);
            });
        }

        @JavascriptInterface
        public void interstitial(String adUnitId, boolean show) {
            runOnUiThread(() -> {
                if (adUnitId != null && !adUnitId.trim().isEmpty()) interstitialId = adUnitId.trim();
                MainActivity.this.interstitial(show);
            });
        }

        @JavascriptInterface
        public void googleSignIn(String webClientId) {
            runOnUiThread(() -> {
                com.google.android.gms.auth.api.signin.GoogleSignInClient client =
                        com.google.android.gms.auth.api.signin.GoogleSignIn.getClient(MainActivity.this,
                                new com.google.android.gms.auth.api.signin.GoogleSignInOptions.Builder(
                                        com.google.android.gms.auth.api.signin.GoogleSignInOptions.DEFAULT_SIGN_IN)
                                        .requestIdToken(webClientId).requestEmail().build());
                client.signOut().addOnCompleteListener(t -> googleLauncher.launch(client.getSignInIntent()));
            });
        }

        @JavascriptInterface
        public void cancelShow() {
            runOnUiThread(() -> pendingShowPlacement = null);
        }

        @JavascriptInterface
        public void loadRewarded(String placementId) {
            runOnUiThread(() -> loadRewardedAd(placementId));
        }

        @JavascriptInterface
        public void showRewarded(String placementId) {
            requestShowRewardedAd(placementId);
        }

        @JavascriptInterface
        public void showAd(String placementId) {
            requestShowRewardedAd(placementId);
        }
    }

    public class AndroidBridge {
        @JavascriptInterface
        public String getDeviceId() {
            try {
                return SecurityGuard.getDeviceFingerprint(getApplicationContext());
            } catch (Throwable ignored) {
                return "unknown";
            }
        }

        @JavascriptInterface
        public String getDeviceModel() {
            try {
                return SecurityGuard.getDeviceModel();
            } catch (Throwable ignored) {
                return "Android";
            }
        }

        @JavascriptInterface
        public boolean isRooted() {
            try {
                return SecurityGuard.isRooted();
            } catch (Throwable ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public void showNotification(String title, String body) {
            try {
                NotificationHelper.show(getApplicationContext(), title, body);
            } catch (Throwable ignored) {}
        }

        @JavascriptInterface
        public void shareText(String text) {
            runOnUiThread(() -> {
                try {
                    Intent sendIntent = new Intent(Intent.ACTION_SEND);
                    sendIntent.putExtra(Intent.EXTRA_TEXT, text == null ? "" : text);
                    sendIntent.setType("text/plain");
                    Intent chooser = Intent.createChooser(sendIntent, "Share");
                    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(chooser);
                } catch (Throwable ignored) {}
            });
        }

        @JavascriptInterface
        public void openExternal(String url) {
            if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) {
                runOnUiThread(() -> {
                    try {
                        Intent viewIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                        viewIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(viewIntent);
                    } catch (Throwable ignored) {}
                });
            }
        }

        @JavascriptInterface
        public void exitApp() {
            runOnUiThread(() -> {
                try {
                    finishAffinity();
                } catch (Throwable ignored) {}
            });
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
