package com.dailyincome.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.unity3d.ads.IUnityAdsInitializationListener;
import com.unity3d.ads.IUnityAdsLoadListener;
import com.unity3d.ads.IUnityAdsShowListener;
import com.unity3d.ads.UnityAds;
import com.unity3d.ads.UnityAdsShowOptions;

public class MainActivity extends AppCompatActivity {
    private WebView webView;
    private String unityGameId = BuildConfig.UNITY_GAME_ID;
    private String defaultPlacementId = BuildConfig.UNITY_PLACEMENT_ID;
    private boolean testMode = BuildConfig.UNITY_TEST_MODE;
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

        // Initialize Unity Ads SDK directly in onCreate (Game ID: 800545130, Placement: BP Rewarded_Android)
        UnityAds.initialize(this, "800545130", false, new IUnityAdsInitializationListener() {
            @Override
            public void onInitializationComplete() {
                // ইনিশিয়ালাইজ সফল হলে বিজ্ঞাপন প্রি-লোড হবে
                loadRewardedAd(defaultPlacementId);
            }

            @Override
            public void onInitializationFailed(UnityAds.UnityAdsInitializationError error, String message) {
                // ব্যর্থ হলে JS-এ এরর পাঠানো হবে
                emitJs("window.onUnityAdFailed && window.onUnityAdFailed(" + quoteJs(message) + ");");
            }
        });

        webView = findViewById(R.id.webView);
        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setJavaScriptCanOpenWindowsAutomatically(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setCacheMode(WebSettings.LOAD_DEFAULT);

        webView.addJavascriptInterface(new UnityAdsBridge(), "UnityAdsBridge");
        webView.addJavascriptInterface(new AndroidBridge(), "Android");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
                    if (host.contains("daily-income") || host.contains("firebase") || host.contains("gstatic") || host.contains("googleapis")) {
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

        // Loads bundled local app asset directly (never triggers AI Studio preview security cookie screen)
        webView.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
    }

    private void loadRewardedAd(String placementId) {
        final String pid = (placementId == null || placementId.trim().isEmpty()) ? defaultPlacementId : placementId.trim();
        UnityAds.load(pid, new IUnityAdsLoadListener() {
            @Override
            public void onUnityAdsAdLoaded(String id) {}

            @Override
            public void onUnityAdsFailedToLoad(String id, UnityAds.UnityAdsLoadError error, String message) {
                emitJs("window.onUnityAdFailed && window.onUnityAdFailed(" + quoteJs(message) + ");");
            }
        });
    }

    private void showRewardedAd(String placementId) {
        final String pid = (placementId == null || placementId.trim().isEmpty()) ? defaultPlacementId : placementId.trim();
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
            if (gameId != null && !gameId.trim().isEmpty()) unityGameId = gameId.trim();
            testMode = isTest;
            runOnUiThread(() -> UnityAds.initialize(MainActivity.this, unityGameId, testMode, new IUnityAdsInitializationListener() {
                @Override
                public void onInitializationComplete() {
                    loadRewardedAd(defaultPlacementId);
                }

                @Override
                public void onInitializationFailed(UnityAds.UnityAdsInitializationError error, String message) {
                    emitJs("window.onUnityAdFailed && window.onUnityAdFailed(" + quoteJs(message) + ");");
                }
            }));
        }

        @JavascriptInterface
        public void loadRewarded(String placementId) {
            loadRewardedAd(placementId);
        }

        @JavascriptInterface
        public void showRewarded(String placementId) {
            showRewardedAd(placementId);
        }

        @JavascriptInterface
        public void showAd(String placementId) {
            showRewardedAd(placementId);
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
