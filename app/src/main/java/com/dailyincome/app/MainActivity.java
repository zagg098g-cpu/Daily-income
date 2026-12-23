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
import com.unity3d.ads.IUnityAdsInitializationListener;
import com.unity3d.ads.IUnityAdsLoadListener;
import com.unity3d.ads.IUnityAdsShowListener;
import com.unity3d.ads.UnityAds;
import com.unity3d.ads.UnityAdsShowOptions;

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
                            return assetLoader.shouldInterceptRequest(request.getUrl());
                        } catch (Throwable ignored) {
                            return null;
                        }
                    }
                    return null;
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
                    showFallbackError("WebView renderer restarted. Please reopen the app.");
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

    // Single-init guarded Unity Ads startup (never crashes app if SDK fails on device/builder)
    private synchronized void initUnityAdsOnce(String gameId, boolean isTest) {
        try {
            if (unityInitStarted || UnityAds.isInitialized()) {
                return;
            }
            unityInitStarted = true;
            unityGameId = (gameId == null || gameId.trim().isEmpty()) ? BuildConfig.UNITY_GAME_ID : gameId.trim();
            testMode = isTest;

            UnityAds.initialize(getApplicationContext(), unityGameId, testMode, new IUnityAdsInitializationListener() {
                @Override
                public void onInitializationComplete() {
                    loadRewardedAd(defaultPlacementId);
                }

                @Override
                public void onInitializationFailed(UnityAds.UnityAdsInitializationError error, String message) {
                    unityInitStarted = false;
                    emitJs("window.onUnityAdFailed && window.onUnityAdFailed(" + quoteJs("INIT " + error.name() + " - " + message) + ");");
                    pendingShowPlacement = null;
                }
            });
        } catch (Throwable t) {
            unityInitStarted = false;
            emitJs("window.onUnityAdFailed && window.onUnityAdFailed(" + quoteJs("Unity SDK init error: " + t.getMessage()) + ");");
        }
    }

    private void loadRewardedAd(String placementId) {
        try {
            final String pid = sanitizePlacement(placementId);
            if (!UnityAds.isInitialized() || isRewardedLoading) return;
            isRewardedLoading = true;
            isRewardedLoaded = false;

            UnityAds.load(pid, new IUnityAdsLoadListener() {
                @Override
                public void onUnityAdsAdLoaded(String id) {
                    isRewardedLoading = false;
                    isRewardedLoaded = true;
                    loadRetries = 0;
                    if (pendingShowPlacement != null) {
                        String toShow = pendingShowPlacement;
                        pendingShowPlacement = null;
                        showRewardedAdNow(toShow);
                    }
                }

                @Override
                public void onUnityAdsFailedToLoad(String id, UnityAds.UnityAdsLoadError error, String message) {
                    isRewardedLoading = false;
                    isRewardedLoaded = false;
                    android.util.Log.e("UnityAds", "Load failed: " + id + " " + error.name() + " " + message);
                    if (loadRetries < 2) {
                        loadRetries++;
                        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> loadRewardedAd(pid), 4000);
                        return;
                    }
                    loadRetries = 0;
                    pendingShowPlacement = null;
                    emitJs("window.onUnityAdFailed && window.onUnityAdFailed(" + quoteJs("LOAD " + error.name() + " - " + message) + ");");
                }
            });
        } catch (Throwable t) {
            isRewardedLoading = false;
            isRewardedLoaded = false;
            pendingShowPlacement = null;
            emitJs("window.onUnityAdFailed && window.onUnityAdFailed(" + quoteJs("Unity load error: " + t.getMessage()) + ");");
        }
    }

    private void requestShowRewardedAd(String placementId) {
        final String pid = sanitizePlacement(placementId);
        runOnUiThread(() -> {
            try {
                if (!UnityAds.isInitialized()) {
                    pendingShowPlacement = pid;
                    initUnityAdsOnce(unityGameId, testMode);
                    return;
                }
                if (isRewardedLoaded) {
                    showRewardedAdNow(pid);
                } else {
                    pendingShowPlacement = pid;
                    loadRewardedAd(pid);
                }
            } catch (Throwable t) {
                emitJs("window.onUnityAdFailed && window.onUnityAdFailed(" + quoteJs("Unity show request error: " + t.getMessage()) + ");");
            }
        });
    }

    private void showRewardedAdNow(String pid) {
        isRewardedLoaded = false;
        runOnUiThread(() -> {
            try {
                UnityAds.show(MainActivity.this, pid, new UnityAdsShowOptions(), new IUnityAdsShowListener() {
                    @Override
                    public void onUnityAdsShowFailure(String id, UnityAds.UnityAdsShowError error, String message) {
                        emitJs("window.onUnityAdFailed && window.onUnityAdFailed(" + quoteJs(message) + ");");
                        loadRewardedAd(pid);
                    }

                    @Override
                    public void onUnityAdsShowStart(String id) {
                        emitJs("window.onUnityAdStarted && window.onUnityAdStarted();");
                    }

                    @Override
                    public void onUnityAdsShowClick(String id) {}

                    @Override
                    public void onUnityAdsShowComplete(String id, UnityAds.UnityAdsShowCompletionState state) {
                        if (state == UnityAds.UnityAdsShowCompletionState.COMPLETED) {
                            emitJs("window.onUnityAdRewarded && window.onUnityAdRewarded();");
                        } else {
                            emitJs("window.onUnityAdSkipped && window.onUnityAdSkipped();");
                        }
                        loadRewardedAd(pid);
                    }
                });
            } catch (Throwable t) {
                emitJs("window.onUnityAdFailed && window.onUnityAdFailed(" + quoteJs("Unity show error: " + t.getMessage()) + ");");
            }
        });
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
