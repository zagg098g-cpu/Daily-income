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
    private static final String SAFE_PLACEMENT_FALLBACK = "Rewarded_Android";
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
        // Unity Placement IDs never contain spaces (e.g. "BP Rewarded_Android" is a display name)
        if (trimmed.isEmpty() || trimmed.contains(" ")) {
            return SAFE_PLACEMENT_FALLBACK;
        }
        return trimmed;
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        NotificationHelper.ensureChannel(this);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            }
        }

        // Virtual HTTPS origin via WebViewAssetLoader:
        // Fixes Google Sign-In origin restrictions and eliminates file:// & security-cookie errors.
        assetLoader = new WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
            .build();

        webView = findViewById(R.id.webView);
        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setJavaScriptCanOpenWindowsAutomatically(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setCacheMode(WebSettings.LOAD_DEFAULT);

        webView.addJavascriptInterface(new UnityAdsBridge(), "UnityAdsBridge");
        webView.addJavascriptInterface(new AndroidBridge(), "Android");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return assetLoader.shouldInterceptRequest(request.getUrl());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                // Initialize Unity Ads AFTER the WebView page is ready so callbacks never get lost
                initUnityAdsOnce(unityGameId, testMode);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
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
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    return true;
                }
                return false;
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                filePathCallback = callback;
                try {
                    Intent intent = params.createIntent();
                    fileChooserLauncher.launch(intent);
                    return true;
                } catch (Exception e) {
                    filePathCallback = null;
                    return false;
                }
            }
        });

        // 1. Load page FIRST on real virtual HTTPS origin (add appassets.androidplatform.net to Firebase Authorized Domains)
        webView.loadUrl("https://appassets.androidplatform.net/assets/index.html");
    }

    // 2. Single-init guarded Unity Ads startup (never double-initializes from Java + JS)
    private synchronized void initUnityAdsOnce(String gameId, boolean isTest) {
        if (unityInitStarted || UnityAds.isInitialized()) {
            return;
        }
        unityInitStarted = true;
        unityGameId = (gameId == null || gameId.trim().isEmpty()) ? BuildConfig.UNITY_GAME_ID : gameId.trim();
        testMode = isTest;

        UnityAds.initialize(this, unityGameId, testMode, new IUnityAdsInitializationListener() {
            @Override
            public void onInitializationComplete() {
                loadRewardedAd(defaultPlacementId);
            }

            @Override
            public void onInitializationFailed(UnityAds.UnityAdsInitializationError error, String message) {
                unityInitStarted = false;
                emitJs("window.onUnityAdFailed && window.onUnityAdFailed(" + quoteJs(message) + ");");
            }
        });
    }

    private void loadRewardedAd(String placementId) {
        final String pid = sanitizePlacement(placementId);
        if (isRewardedLoading) return;
        isRewardedLoading = true;
        isRewardedLoaded = false;

        UnityAds.load(pid, new IUnityAdsLoadListener() {
            @Override
            public void onUnityAdsAdLoaded(String id) {
                isRewardedLoading = false;
                isRewardedLoaded = true;
                // If user tapped Watch Ad before load finished, show automatically now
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
                pendingShowPlacement = null;
                emitJs("window.onUnityAdFailed && window.onUnityAdFailed(" + quoteJs(message) + ");");
            }
        });
    }

    private void requestShowRewardedAd(String placementId) {
        final String pid = sanitizePlacement(placementId);
        runOnUiThread(() -> {
            if (!UnityAds.isInitialized()) {
                pendingShowPlacement = pid;
                initUnityAdsOnce(unityGameId, testMode);
                return;
            }
            if (isRewardedLoaded) {
                showRewardedAdNow(pid);
            } else {
                // Wait for ad to finish loading, then auto-show
                pendingShowPlacement = pid;
                loadRewardedAd(pid);
            }
        });
    }

    private void showRewardedAdNow(String pid) {
        isRewardedLoaded = false;
        runOnUiThread(() -> UnityAds.show(MainActivity.this, pid, new UnityAdsShowOptions(), new IUnityAdsShowListener() {
            @Override
            public void onUnityAdsShowFailure(String id, UnityAds.UnityAdsShowError error, String message) {
                emitJs("window.onUnityAdFailed && window.onUnityAdFailed(" + quoteJs(message) + ");");
                loadRewardedAd(pid);
            }

            @Override
            public void onUnityAdsShowStart(String id) {}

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
        }));
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
    }

    private void emitJs(String js) {
        runOnUiThread(() -> {
            if (webView != null) webView.evaluateJavascript(js, null);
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
            return SecurityGuard.getDeviceFingerprint(getApplicationContext());
        }

        @JavascriptInterface
        public String getDeviceModel() {
            return SecurityGuard.getDeviceModel();
        }

        @JavascriptInterface
        public boolean isRooted() {
            return SecurityGuard.isRooted();
        }

        @JavascriptInterface
        public void showNotification(String title, String body) {
            NotificationHelper.show(getApplicationContext(), title, body);
        }

        @JavascriptInterface
        public void shareText(String text) {
            Intent sendIntent = new Intent(Intent.ACTION_SEND);
            sendIntent.putExtra(Intent.EXTRA_TEXT, text);
            sendIntent.setType("text/plain");
            startActivity(Intent.createChooser(sendIntent, "Share"));
        }

        @JavascriptInterface
        public void openExternal(String url) {
            if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            }
        }

        @JavascriptInterface
        public void exitApp() {
            finishAffinity();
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
